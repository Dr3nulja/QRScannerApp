package com.example.qrscannerapp;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.util.Log;

import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Отправка отчётов и очередь неотправленных.
 *
 * Нет связи — отчёт целиком (поля, подпись, фото) ложится в files/outbox/<client_uuid>/,
 * а WorkManager отправляет его сам, когда появится сеть, даже если приложение закрыто.
 * Повтор безопасен: сервер не создаёт дубль по client_uuid.
 */
public final class Outbox {

    public static final String WORK_NAME = "outbox";

    private static final String TAG = "Outbox";
    private static final String DIR = "outbox";
    private static final String REPORT = "report.json";
    private static final String BEFORE = "before.jpg";
    private static final String AFTER = "after.jpg";
    // Сервер отказал (ошибка в данных) — повтор не поможет, отчёт ждёт решения монтажника
    private static final String REJECTED = "rejected.txt";

    private Outbox() {
    }

    /** Ответ сервера. code = -1 — до сервера не достучались. */
    public static final class Result {
        public final int code;
        public final boolean ok;
        public final String validationError;

        Result(int code, boolean ok, String validationError) {
            this.code = code;
            this.ok = ok;
            this.validationError = validationError;
        }

        /** Сервер получил отчёт, но не принял его: повтор того же самого не поможет. */
        public boolean rejected() {
            return code == 422 || (code == 200 && !ok);
        }
    }

    public static final Result NOT_SENT = new Result(-1, false, null);

    /** Неотправленный отчёт в очереди. */
    public static final class Item {
        public final String summary;
        public final String rejectedReason;

        Item(String summary, String rejectedReason) {
            this.summary = summary;
            this.rejectedReason = rejectedReason;
        }
    }

    // ---------- Отправка ----------

    public static boolean isOnline(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return true;
        Network network = cm.getActiveNetwork();
        NetworkCapabilities caps = network != null ? cm.getNetworkCapabilities(network) : null;
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    /**
     * POST отчёта. fields — все текстовые поля (подпись уже внутри), фото — файлами,
     * здесь они уменьшаются и кодируются. Вызывать не из UI-потока.
     */
    public static Result upload(String endpoint, Map<String, String> fields, File before, File after) {
        int responseCode = -1;
        try {
            Map<String, String> data = new LinkedHashMap<>(fields);
            data.put("photo_before", PhotoUtils.toBase64Jpeg(PhotoUtils.load(before, PhotoUtils.UPLOAD_MAX_SIDE)));
            data.put("photo_after", PhotoUtils.toBase64Jpeg(PhotoUtils.load(after, PhotoUtils.UPLOAD_MAX_SIDE)));

            StringBuilder body = new StringBuilder();
            for (Map.Entry<String, String> entry : data.entrySet()) {
                if (body.length() > 0) body.append('&');
                body.append(entry.getKey()).append('=')
                        .append(URLEncoder.encode(entry.getValue() != null ? entry.getValue() : "", "UTF-8"));
            }

            HttpURLConnection conn = (HttpURLConnection) new URL(ServerConfig.BASE_URL + endpoint).openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(20000);
            // Два фото и подпись по мобильной сети — даём время
            conn.setReadTimeout(60000);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setRequestProperty("Accept", "application/json");

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }

            responseCode = conn.getResponseCode();
            String response = readAll(responseCode < 400 ? conn.getInputStream() : conn.getErrorStream());
            conn.disconnect();
            Log.d(TAG, "Response " + responseCode + ": "
                    + (response.length() > 300 ? response.substring(0, 300) : response));

            if (responseCode == 200) {
                boolean ok;
                try {
                    ok = "ok".equals(new JSONObject(response).optString("status"));
                } catch (Exception e) {
                    ok = false;
                }
                return new Result(200, ok, null);
            }
            return new Result(responseCode, false, responseCode == 422 ? firstValidationError(response) : null);
        } catch (Exception e) {
            Log.e(TAG, "Send error", e);
            return new Result(responseCode, false, null);
        }
    }

    // ---------- Очередь ----------

    /**
     * Кладёт отчёт в очередь. Фото копируются: форма удалит свои файлы при очистке.
     * Папка появляется под настоящим именем только целиком записанной — фоновая
     * отправка никогда не увидит половину отчёта.
     */
    public static synchronized boolean save(Context context, String endpoint, Map<String, String> fields,
                                            File before, File after, String signedApartmentKey, String summary) {
        File root = rootDir(context);
        String id = fields.get("client_uuid");
        if (id == null || id.isEmpty()) id = String.valueOf(System.currentTimeMillis());
        File target = new File(root, id);
        File tmp = new File(root, ".tmp-" + id);
        try {
            deleteRecursive(tmp);
            if (!tmp.mkdirs()) throw new IOException("Cannot create " + tmp);

            JSONObject json = new JSONObject();
            json.put("endpoint", endpoint);
            json.put("signed_key", signedApartmentKey != null ? signedApartmentKey : "");
            json.put("summary", summary != null ? summary : "");
            json.put("created", System.currentTimeMillis());
            JSONObject jsonFields = new JSONObject();
            for (Map.Entry<String, String> entry : fields.entrySet()) {
                jsonFields.put(entry.getKey(), entry.getValue() != null ? entry.getValue() : "");
            }
            json.put("fields", jsonFields);
            writeText(new File(tmp, REPORT), json.toString());

            if (before != null && before.exists()) copy(before, new File(tmp, BEFORE));
            if (after != null && after.exists()) copy(after, new File(tmp, AFTER));

            // Тот же отчёт уже в очереди (повторное нажатие) — заменяем
            deleteRecursive(target);
            if (!tmp.renameTo(target)) throw new IOException("Cannot rename " + tmp);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Cannot save report", e);
            deleteRecursive(tmp);
            return false;
        }
    }

    /**
     * Отправляет всё, что ждёт в очереди. false — что-то не ушло из-за связи
     * или ошибки сервера, стоит повторить позже.
     */
    public static boolean sendAll(Context context) {
        boolean allSent = true;
        for (File dir : itemDirs(context)) {
            if (new File(dir, REJECTED).exists()) continue;
            try {
                JSONObject json = new JSONObject(readText(new File(dir, REPORT)));
                JSONObject jsonFields = json.getJSONObject("fields");
                Map<String, String> fields = new LinkedHashMap<>();
                Iterator<String> keys = jsonFields.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    fields.put(key, jsonFields.optString(key, ""));
                }

                Result result = upload(json.getString("endpoint"), fields,
                        new File(dir, BEFORE), new File(dir, AFTER));
                if (result.ok) {
                    String signedKey = json.optString("signed_key", "");
                    if (!signedKey.isEmpty()) SignedApartments.markSigned(context, signedKey);
                    deleteRecursive(dir);
                } else if (result.rejected()) {
                    String reason = result.validationError != null ? result.validationError : "HTTP " + result.code;
                    writeText(new File(dir, REJECTED), reason);
                } else {
                    // Связи нет или сервер лежит — остальные отчёты тоже не уйдут
                    return false;
                }
            } catch (Exception e) {
                // Файл испорчен — повторять бессмысленно
                Log.e(TAG, "Broken report " + dir, e);
                try {
                    writeText(new File(dir, REJECTED), String.valueOf(e.getMessage()));
                } catch (IOException ignored) {
                    allSent = false;
                }
            }
        }
        return allSent;
    }

    /** Запускает фоновую отправку: выполнится, как только будет сеть. */
    public static void schedule(Context context, ExistingWorkPolicy policy) {
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(OutboxWorker.class)
                .setConstraints(new Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build();
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, policy, request);
    }

    public static List<Item> items(Context context) {
        List<Item> result = new ArrayList<>();
        for (File dir : itemDirs(context)) {
            String summary = "";
            try {
                summary = new JSONObject(readText(new File(dir, REPORT))).optString("summary", "");
            } catch (Exception ignored) {
            }
            String reason = null;
            File rejected = new File(dir, REJECTED);
            if (rejected.exists()) {
                try {
                    reason = readText(rejected);
                } catch (IOException e) {
                    reason = "";
                }
            }
            result.add(new Item(summary, reason));
        }
        return result;
    }

    /** Удаляет отчёты, которые сервер отказался принять. */
    public static synchronized void deleteRejected(Context context) {
        for (File dir : itemDirs(context)) {
            if (new File(dir, REJECTED).exists()) deleteRecursive(dir);
        }
    }

    // ---------- Файлы ----------

    private static File rootDir(Context context) {
        File root = new File(context.getFilesDir(), DIR);
        if (!root.exists() && !root.mkdirs()) Log.w(TAG, "Cannot create " + root);
        return root;
    }

    // Старые — первыми; недописанные (.tmp-) не берём
    private static List<File> itemDirs(Context context) {
        File[] dirs = rootDir(context).listFiles(f -> f.isDirectory() && !f.getName().startsWith("."));
        if (dirs == null) return new ArrayList<>();
        Arrays.sort(dirs, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        return new ArrayList<>(Arrays.asList(dirs));
    }

    private static void copy(File from, File to) throws IOException {
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        }
    }

    private static void writeText(File file, String text) throws IOException {
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String readText(File file) throws IOException {
        return readAll(new FileInputStream(file));
    }

    static String readAll(InputStream stream) throws IOException {
        if (stream == null) return "";
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (result.length() > 0) result.append('\n');
                result.append(line);
            }
        }
        return result.toString();
    }

    private static void deleteRecursive(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteRecursive(child);
        }
        if (!file.delete()) Log.w(TAG, "Cannot delete " + file);
    }

    // {"status":"error","errors":{"apartment":["..."]}} -> первый текст ошибки
    private static String firstValidationError(String response) {
        try {
            JSONObject errors = new JSONObject(response).optJSONObject("errors");
            if (errors == null) return null;
            Iterator<String> keys = errors.keys();
            if (!keys.hasNext()) return null;
            return errors.getJSONArray(keys.next()).optString(0, null);
        } catch (Exception e) {
            return null;
        }
    }
}
