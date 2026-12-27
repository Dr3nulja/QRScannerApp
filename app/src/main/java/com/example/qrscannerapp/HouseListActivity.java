package com.example.qrscannerapp;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.util.Log;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.work.ExistingWorkPolicy;
import androidx.work.WorkManager;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import androidx.appcompat.app.AlertDialog;

public class HouseListActivity extends BaseActivity {

    ListView listView;
    TextView tvLoading;
    TextView tvInstaller;
    TextView tvOutbox;
    private boolean loading = false;
    ArrayList<House> houses = new ArrayList<>();

    private static final String TAG = "HouseListActivity";
    // Последний загруженный список домов — для работы без связи
    private static final String HOUSE_CACHE = "houses.json";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_house_list);

        View houseListRoot = findViewById(R.id.houseListRoot);
        final int initialPaddingLeft = houseListRoot.getPaddingLeft();
        final int initialPaddingTop = houseListRoot.getPaddingTop();
        final int initialPaddingRight = houseListRoot.getPaddingRight();
        final int initialPaddingBottom = houseListRoot.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(houseListRoot, (view, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(
                    initialPaddingLeft + systemBars.left,
                    initialPaddingTop + systemBars.top,
                    initialPaddingRight + systemBars.right,
                    initialPaddingBottom + systemBars.bottom
            );
            return insets;
        });
        ViewCompat.requestApplyInsets(houseListRoot);

        listView = findViewById(R.id.listHouses);
        tvLoading = findViewById(R.id.tvLoading);
        listView.setEmptyView(tvLoading);
        // Ошибка или пустой список — нажатие загружает заново
        tvLoading.setOnClickListener(v -> loadHousesFromServer());

        tvInstaller = findViewById(R.id.tvInstaller);
        tvInstaller.setOnClickListener(v -> askInstallerName());
        updateInstallerLabel();
        if (InstallerPrefs.getName(this).isEmpty()) {
            askInstallerName();
        }

        // Шестерёнка: язык и размер шрифта
        findViewById(R.id.btnSettings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));

        // Отчёты, сохранённые без связи: счётчик обновляется, когда фоновая отправка что-то сделала
        tvOutbox = findViewById(R.id.tvOutbox);
        tvOutbox.setOnClickListener(v -> showOutboxDialog());
        WorkManager.getInstance(this).getWorkInfosForUniqueWorkLiveData(Outbox.WORK_NAME)
                .observe(this, infos -> updateOutboxLabel());
        // На случай, если отправку отменила система: очередь не пустая — запускаем снова
        Outbox.schedule(this, ExistingWorkPolicy.KEEP);

        TextView tvVersion = findViewById(R.id.tvVersion);
        tvVersion.setText(getString(R.string.app_version, BuildConfig.VERSION_NAME));

        // Hooldus — отдельная заявка на обслуживание, без выбора дома из списка
        findViewById(R.id.btnMaintenance).setOnClickListener(v -> {
            if (InstallerPrefs.getName(this).isEmpty()) {
                askInstallerName();
                return;
            }
            startActivity(new Intent(this, MaintenanceActivity.class));
        });

        loadHousesFromServer();

        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (InstallerPrefs.getName(this).isEmpty()) {
                askInstallerName();
                return;
            }
            House selectedHouse = houses.get(position);

            Intent intent = new Intent(this, MainActivity.class);
            intent.putExtra("HOUSE_ID", selectedHouse.id);
            intent.putExtra(
                    "HOUSE_ADDRESS",
                    selectedHouse.city + ", " + selectedHouse.address
            );
            if (selectedHouse.hasTask()) {
                intent.putExtra("DEVICE_TYPE", selectedHouse.deviceType);
                intent.putExtra("ACTION_TYPE", selectedHouse.actionType);
            }
            startActivity(intent);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateOutboxLabel();
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        // Вернулись из формы — контора могла добавить или снять задачи
        loadHousesFromServer();
    }

    private void updateOutboxLabel() {
        List<Outbox.Item> items = Outbox.items(this);
        int rejected = 0;
        for (Outbox.Item item : items) {
            if (item.rejectedReason != null) rejected++;
        }
        int waiting = items.size() - rejected;
        if (items.isEmpty()) {
            tvOutbox.setVisibility(View.GONE);
            return;
        }
        StringBuilder text = new StringBuilder();
        if (waiting > 0) text.append(getString(R.string.outbox_waiting, waiting));
        if (rejected > 0) {
            if (text.length() > 0) text.append('\n');
            text.append(getString(R.string.outbox_rejected, rejected));
        }
        tvOutbox.setText(text);
        tvOutbox.setVisibility(View.VISIBLE);
    }

    private void showOutboxDialog() {
        List<Outbox.Item> items = Outbox.items(this);
        if (items.isEmpty()) {
            updateOutboxLabel();
            return;
        }
        StringBuilder message = new StringBuilder(getString(R.string.outbox_dialog_message));
        boolean hasRejected = false;
        for (Outbox.Item item : items) {
            message.append("\n\n• ").append(item.summary);
            if (item.rejectedReason != null) {
                hasRejected = true;
                message.append('\n').append(getString(R.string.outbox_item_rejected, item.rejectedReason));
            }
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(R.string.outbox_dialog_title)
                .setMessage(message)
                .setPositiveButton(R.string.outbox_send_now, (d, w) -> {
                    Outbox.schedule(this, ExistingWorkPolicy.REPLACE);
                    Toast.makeText(this, Outbox.isOnline(this) ? R.string.outbox_sending
                            : R.string.outbox_no_network, Toast.LENGTH_LONG).show();
                })
                .setNegativeButton(R.string.btn_cancel, null);
        if (hasRejected) {
            builder.setNeutralButton(R.string.outbox_delete_rejected, (d, w) -> new AlertDialog.Builder(this)
                    .setMessage(R.string.outbox_delete_confirm)
                    .setPositiveButton(R.string.btn_delete, (d2, w2) -> {
                        Outbox.deleteRejected(this);
                        updateOutboxLabel();
                    })
                    .setNegativeButton(R.string.btn_cancel, null)
                    .show());
        }
        builder.show();
    }

    private void updateInstallerLabel() {
        String name = InstallerPrefs.getName(this);
        tvInstaller.setText(getString(R.string.installer_change, name.isEmpty() ? "—" : name));
    }

    // Имя монтажника: обязательно один раз, потом можно сменить нажатием в шапке
    private void askInstallerName() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setHint(R.string.installer_hint);
        input.setText(InstallerPrefs.getName(this));
        input.setSelection(input.getText().length());

        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        android.widget.FrameLayout container = new android.widget.FrameLayout(this);
        container.setPadding(padding, 0, padding, 0);
        container.addView(input);

        boolean firstTime = InstallerPrefs.getName(this).isEmpty();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.installer_dialog_title)
                .setMessage(R.string.installer_dialog_message)
                .setView(container)
                .setCancelable(!firstTime)
                .setPositiveButton(R.string.btn_ok, null)
                .create();
        // Своя проверка, чтобы пустое имя не закрывало диалог
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty()) {
                input.setError(getString(R.string.installer_required));
                return;
            }
            InstallerPrefs.setName(this, name);
            updateInstallerLabel();
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void loadHousesFromServer() {
        if (loading) return;
        loading = true;
        tvLoading.setText(R.string.house_list_loading);

        new Thread(() -> {
            ArrayList<House> loaded = null;
            boolean fromCache = false;
            try {
                URL url = new URL(ServerConfig.BASE_URL + "/get_house_list");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);

                if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) {
                    throw new java.io.IOException("HTTP " + conn.getResponseCode());
                }

                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8)
                );

                StringBuilder json = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    json.append(line);
                }
                reader.close();
                conn.disconnect();

                loaded = parseHouses(json.toString());
                // Запоминаем список: без связи (подвал) монтажник работает по нему
                writeHouseCache(json.toString());

            } catch (Exception e) {
                Log.e(TAG, "Ошибка загрузки домов", e);
                try {
                    String cached = readHouseCache();
                    if (cached != null) {
                        loaded = parseHouses(cached);
                        fromCache = true;
                    }
                } catch (Exception cacheError) {
                    Log.e(TAG, "Сохранённый список домов не читается", cacheError);
                }
            }

            final ArrayList<House> result = loaded;
            final boolean offline = fromCache;
            runOnUiThread(() -> {
                loading = false;
                if (result == null) {
                    houses.clear();
                    listView.setAdapter(null);
                    tvLoading.setText(R.string.house_list_error);
                    Toast.makeText(this, R.string.house_list_load_failed, Toast.LENGTH_LONG).show();
                    return;
                }
                tvLoading.setText(R.string.house_list_empty);
                houses.clear();
                houses.addAll(result);
                ArrayAdapter<House> adapter = new HouseAdapter(this, houses);
                listView.setAdapter(adapter);
                if (offline) {
                    Toast.makeText(this, R.string.house_list_offline, Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    private static ArrayList<House> parseHouses(String json) throws org.json.JSONException {
        JSONArray array = new JSONArray(json);
        ArrayList<House> loaded = new ArrayList<>();

        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.getJSONObject(i);

            House house = new House();
            house.id = obj.getInt("id");
            house.city = obj.getString("City");
            house.address = obj.getString("address");

            // Задачи из дашборда: каждая задача = отдельная строка в списке
            JSONArray tasks = obj.optJSONArray("tasks");
            if (tasks == null || tasks.length() == 0) {
                loaded.add(house);
            } else {
                for (int t = 0; t < tasks.length(); t++) {
                    JSONObject task = tasks.getJSONObject(t);
                    loaded.add(house.withTask(
                            task.optString("device_type", null),
                            task.optString("action_type", null)
                    ));
                }
            }
        }
        return loaded;
    }

    private File houseCacheFile() {
        return new File(getFilesDir(), HOUSE_CACHE);
    }

    // Пишем во временный файл и переименовываем: оборванная запись не испортит старый список
    private void writeHouseCache(String json) {
        File target = houseCacheFile();
        File tmp = new File(getFilesDir(), HOUSE_CACHE + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            out.write(json.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.w(TAG, "Не удалось сохранить список домов", e);
            return;
        }
        if (!tmp.renameTo(target)) {
            Log.w(TAG, "Не удалось сохранить список домов: " + target);
        }
    }

    private String readHouseCache() throws IOException {
        File file = houseCacheFile();
        if (!file.exists()) return null;
        return Outbox.readAll(new FileInputStream(file));
    }

    private static class HouseAdapter extends ArrayAdapter<House> {

        private final LayoutInflater inflater;

        HouseAdapter(HouseListActivity context, ArrayList<House> houses) {
            super(context, R.layout.item_house, houses);
            this.inflater = LayoutInflater.from(context);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;

            if (convertView == null) {
                convertView = inflater.inflate(R.layout.item_house, parent, false);
                holder = new ViewHolder();
                holder.title = convertView.findViewById(R.id.tvHouseTitle);
                holder.address = convertView.findViewById(R.id.tvHouseAddress);
                holder.task = convertView.findViewById(R.id.tvHouseTask);
                convertView.setTag(holder);
            } else {
                holder = (ViewHolder) convertView.getTag();
            }

            House house = getItem(position);
            if (house != null) {
                holder.title.setText(house.address);
                holder.address.setText(house.city);
                if (house.hasTask()) {
                    holder.task.setText(House.taskLabelRes(house.deviceType, house.actionType));
                    holder.task.setVisibility(View.VISIBLE);
                } else {
                    holder.task.setVisibility(View.GONE);
                }
            }

            return convertView;
        }

        private static class ViewHolder {
            TextView title;
            TextView address;
            TextView task;
        }
    }
}
