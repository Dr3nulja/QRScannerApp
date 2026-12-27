package com.example.qrscannerapp;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.work.ExistingWorkPolicy;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Короткая форма Hooldus: квартира → что сделано и материал (или причина —
 * для пломб и термостата) → одно фото → подпись жильца.
 * Жилец видит текст прямо над полем подписи: знает, под чем подписывается.
 * Уходит в /insert_hooldus; без связи — в очередь (Outbox), как и полная форма.
 */
public class HooldusFormActivity extends BaseActivity {

    private static final String ENDPOINT = "/insert_hooldus";

    private String kind;
    private String address;

    private EditText etApartment;
    private EditText etText;
    private TextView tvStatement;
    private ImageView imgPhoto;
    private TextView tvPhotoPlaceholder;
    private SignatureView signatureView;
    private View btnSave;

    // Фото лежит файлом: переживает перезапуск экрана, пока открыта камера
    private File photoFile;
    private File pendingPhotoFile;
    // id отчёта: повторная отправка не создаёт дубль на сервере
    private String clientUuid;
    private boolean sending = false;

    /** Открыть форму для вида Hooldus (MaintenanceActivity.KIND_*) и адреса. */
    public static Intent intent(Context context, String kind, String address) {
        return new Intent(context, HooldusFormActivity.class)
                .putExtra(MaintenanceActivity.EXTRA_KIND, kind)
                .putExtra(MaintenanceActivity.EXTRA_ADDRESS, address);
    }

    /** Пломбы и термостат: вместо «что сделано» — причина. */
    private boolean asksReason() {
        return MaintenanceActivity.KIND_SEALS.equals(kind) || MaintenanceActivity.KIND_THERMOSTAT.equals(kind);
    }

    private final ActivityResultLauncher<Intent> largeSignatureLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK) return;
                Bitmap large = SignatureActivity.readResult(this);
                if (large != null) {
                    signatureView.setSignature(large);
                } else {
                    signatureView.clear();
                }
            });

    private final ActivityResultLauncher<Uri> takePictureLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), this::onPhotoTaken);

    private final ActivityResultLauncher<String> cameraPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    openCamera();
                } else {
                    Toast.makeText(this, R.string.camera_permission_needed, Toast.LENGTH_LONG).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_hooldus_form);

        kind = getIntent().getStringExtra(MaintenanceActivity.EXTRA_KIND);
        address = getIntent().getStringExtra(MaintenanceActivity.EXTRA_ADDRESS);
        if (savedInstanceState != null) {
            photoFile = fileOrNull(savedInstanceState.getString("photo_file"));
            pendingPhotoFile = fileOrNull(savedInstanceState.getString("pending_file"));
            clientUuid = savedInstanceState.getString("client_uuid");
        }
        if (clientUuid == null) clientUuid = UUID.randomUUID().toString();

        View root = findViewById(R.id.hooldusScroll);
        final int left = root.getPaddingLeft();
        final int top = root.getPaddingTop();
        final int right = root.getPaddingRight();
        final int bottom = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);

        ((TextView) findViewById(R.id.tvHooldusTitle)).setText(
                getString(R.string.hooldus_form_title, getString(MaintenanceActivity.kindLabelRes(kind))));
        ((TextView) findViewById(R.id.tvHooldusAddress)).setText(address);
        ((TextView) findViewById(R.id.tvHooldusInstaller)).setText(
                getString(R.string.installer_label, InstallerPrefs.getName(this)));

        etApartment = findViewById(R.id.etHooldusApartment);
        etText = findViewById(R.id.etHooldusText);
        tvStatement = findViewById(R.id.tvHooldusStatement);
        imgPhoto = findViewById(R.id.imgHooldusPhoto);
        tvPhotoPlaceholder = findViewById(R.id.tvHooldusPhotoPlaceholder);
        signatureView = findViewById(R.id.hooldusSignatureView);
        btnSave = findViewById(R.id.btnHooldusSave);

        ((TextView) findViewById(R.id.tvHooldusTextTitle)).setText(
                asksReason() ? R.string.hooldus_section_reason : R.string.hooldus_section_work);
        etText.setHint(asksReason() ? R.string.hint_hooldus_reason : R.string.hint_hooldus_work);

        TextWatcher statementUpdater = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateStatement();
            }
        };
        etText.addTextChangedListener(statementUpdater);
        etApartment.addTextChangedListener(statementUpdater);
        updateStatement();

        findViewById(R.id.btnHooldusBack).setOnClickListener(v -> leaveForm());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                leaveForm();
            }
        });
        findViewById(R.id.btnHooldusPhoto).setOnClickListener(v -> openCamera());
        findViewById(R.id.btnHooldusClearSignature).setOnClickListener(v -> signatureView.clear());
        findViewById(R.id.btnHooldusLargeSignature).setOnClickListener(v ->
                largeSignatureLauncher.launch(SignatureActivity.intent(
                        this, signatureView.getSignatureBitmap(), statementText())));
        btnSave.setOnClickListener(v -> save());
        // Как в обычной форме: случайное нажатие не стирает фото и подпись без вопроса
        findViewById(R.id.btnHooldusClear).setOnClickListener(v -> {
            if (sending) return;
            if (!hasUnsavedData()) {
                clearForm();
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle(R.string.clear_confirm_title)
                    .setMessage(R.string.clear_confirm_message)
                    .setPositiveButton(R.string.btn_clear_confirm, (dialog, which) -> clearForm())
                    .setNegativeButton(R.string.btn_cancel, null)
                    .show();
        });

        showPreview();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("photo_file", photoFile != null ? photoFile.getPath() : null);
        outState.putString("pending_file", pendingPhotoFile != null ? pendingPhotoFile.getPath() : null);
        outState.putString("client_uuid", clientUuid);
    }

    // Текст над подписью: что жилец подтверждает своей подписью
    private String statementText() {
        String text = etText.getText().toString().trim();
        String apartment = etApartment.getText().toString().trim();
        String place = apartment.isEmpty() ? address : getString(R.string.hooldus_place_apartment, address, apartment);
        return getString(asksReason() ? R.string.hooldus_statement_reason : R.string.hooldus_statement_work,
                getString(MaintenanceActivity.kindLabelRes(kind)), place,
                text.isEmpty() ? "—" : text);
    }

    private void updateStatement() {
        tvStatement.setText(statementText());
    }

    private static File fileOrNull(String path) {
        return path != null ? new File(path) : null;
    }

    private void openCamera() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
            return;
        }
        try {
            File dir = new File(getFilesDir(), "photos");
            if (!dir.exists() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
            pendingPhotoFile = new File(dir, "hooldus_" + System.currentTimeMillis() + ".jpg");
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", pendingPhotoFile);
            takePictureLauncher.launch(uri);
        } catch (Exception e) {
            Log.e("CAMERA", "Cannot open camera", e);
            pendingPhotoFile = null;
            Toast.makeText(this, R.string.camera_error, Toast.LENGTH_LONG).show();
        }
    }

    private void onPhotoTaken(Boolean success) {
        File taken = pendingPhotoFile;
        pendingPhotoFile = null;
        if (!Boolean.TRUE.equals(success) || taken == null || !taken.exists() || taken.length() == 0) {
            deleteQuietly(taken);
            if (Boolean.TRUE.equals(success)) {
                Toast.makeText(this, R.string.photo_error, Toast.LENGTH_LONG).show();
            }
            return;
        }
        deleteQuietly(photoFile);
        photoFile = taken;
        showPreview();
    }

    private void showPreview() {
        Bitmap preview = PhotoUtils.load(photoFile, PhotoUtils.PREVIEW_MAX_SIDE);
        if (preview != null) {
            imgPhoto.setImageBitmap(preview);
        } else {
            imgPhoto.setImageDrawable(null);
        }
        tvPhotoPlaceholder.setVisibility(preview != null ? View.GONE : View.VISIBLE);
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists() && !file.delete()) {
            Log.w("CAMERA", "Cannot delete " + file);
        }
    }

    private boolean hasUnsavedData() {
        return !etApartment.getText().toString().trim().isEmpty()
                || !etText.getText().toString().trim().isEmpty()
                || photoFile != null || signatureView.hasSignature();
    }

    private void leaveForm() {
        if (sending || !hasUnsavedData()) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.leave_confirm_title)
                .setMessage(R.string.leave_confirm_message)
                .setPositiveButton(R.string.btn_leave, (dialog, which) -> finish())
                .setNegativeButton(R.string.btn_stay, null)
                .show();
    }

    private void save() {
        if (sending) return;
        if (etApartment.getText().toString().trim().isEmpty()) {
            showError(etApartment, getString(R.string.error_apartment));
            return;
        }
        if (etText.getText().toString().trim().isEmpty()) {
            showError(etText, getString(asksReason() ? R.string.error_hooldus_reason : R.string.error_hooldus_work));
            return;
        }

        List<String> warnings = new ArrayList<>();
        if (photoFile == null) warnings.add(getString(R.string.warn_hooldus_photo));
        if (!signatureView.hasSignature()) warnings.add(getString(R.string.warn_signature));
        if (warnings.isEmpty()) {
            send();
        } else {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.warn_title)
                    .setMessage("• " + TextUtils.join("\n• ", warnings))
                    .setPositiveButton(R.string.btn_send_anyway, (dialog, which) -> send())
                    .setNegativeButton(R.string.btn_cancel, null)
                    .show();
        }
    }

    private void showError(EditText field, String message) {
        field.setError(message);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        field.getParent().requestChildFocus(field, field);
        field.requestFocus();
    }

    private void send() {
        if (sending) return;
        setSending(true);

        final String apartment = etApartment.getText().toString().trim();
        final boolean withSignature = signatureView.hasSignature();
        final Map<String, String> data = new LinkedHashMap<>();
        data.put("kind", kind);
        data.put("address", address);
        data.put("client_uuid", clientUuid);
        data.put("installer", InstallerPrefs.getName(this));
        data.put("apartment", apartment);
        data.put("comment", etText.getText().toString().trim());
        data.put("signature", withSignature
                ? PhotoUtils.toBase64Jpeg(signatureView.getSignatureBitmap()) : "");
        final File photo = photoFile;
        final String signedKey = withSignature ? SignedApartments.key(-1, address, apartment) : null;
        final String summary = getString(R.string.outbox_summary_hooldus,
                getString(MaintenanceActivity.kindLabelRes(kind)), address, apartment);
        final Context app = getApplicationContext();

        new Thread(() -> {
            // Одно фото — в поле «после»: на сайте оно подписано просто «Foto»
            Outbox.Result result = Outbox.isOnline(app)
                    ? Outbox.upload(ENDPOINT, data, null, photo)
                    : Outbox.NOT_SENT;

            boolean queued = false;
            if (!result.ok && !result.rejected()) {
                queued = Outbox.save(app, ENDPOINT, data, null, photo, signedKey, summary);
                if (queued) Outbox.schedule(app, ExistingWorkPolicy.APPEND_OR_REPLACE);
            }
            if (result.ok) {
                SignedApartments.markSigned(app, signedKey);
            }

            final boolean savedOnPhone = queued;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                setSending(false);
                if (result.ok || savedOnPhone) {
                    Toast.makeText(this, savedOnPhone ? R.string.saved_offline_cleared
                            : R.string.maintenance_sent_cleared, Toast.LENGTH_LONG).show();
                    clearForm();
                } else if (result.validationError != null) {
                    Toast.makeText(this, result.validationError, Toast.LENGTH_LONG).show();
                } else if (result.code > 0) {
                    Toast.makeText(this, getString(R.string.server_error_code, result.code), Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, R.string.send_error_kept, Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    // Отправлено — форма пустая для следующей квартиры по тому же адресу
    private void clearForm() {
        etApartment.setText("");
        etApartment.setError(null);
        etText.setText("");
        etText.setError(null);
        deleteQuietly(photoFile);
        photoFile = null;
        showPreview();
        signatureView.clear();
        clientUuid = UUID.randomUUID().toString();
        findViewById(R.id.hooldusScroll).scrollTo(0, 0);
    }

    private void setSending(boolean value) {
        sending = value;
        btnSave.setEnabled(!value);
        ((TextView) btnSave).setText(value ? R.string.sending : R.string.btn_save);
    }
}
