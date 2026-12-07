package com.example.qrscannerapp;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;


import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class MainActivity extends AppCompatActivity {

    private EditText etApartment, etQrId, etLastReading;
    private EditText etKitchenComment, etBathroomComment;
    private EditText etAllocatorLocationComment, etAllocatorComment;
    private EditText etRadiatorTypeOther, etRadiatorPanelTypeOther, etRadiatorWidthOther, etRadiatorDepthOther, etRadiatorHeightOther, etRadiatorLengthOther;
    private EditText etPhotoBeforeComment, etPhotoAfterComment;
    private EditText etRadiatorRibs;
    private View radiatorRibsGroup, radiatorHeightGroup, radiatorPanelTypeGroup;
    private TextView tvHouse;

    private RadioGroup rgDeviceType, rgAction;
    private RadioGroup rgDNType, rgWaterType, rgSize;
    private CheckBox cbKitchenFloor, cbKitchenCeiling, cbBathroomFloor, cbBathroomCeiling;
    private RadioGroup rgAllocatorLocation;
    private Spinner spRadiatorType, spRadiatorPanelType, spRadiatorWidth, spRadiatorDepth, spRadiatorHeight, spRadiatorLength;

    private View waterMeterSection, allocatorSection, beforePhotoGroup, lastReadingGroup;

    private ImageView imgBefore, imgAfter;
    private TextView tvBeforePlaceholder, tvAfterPlaceholder;
    // Полноразмерные фото лежат файлами: переживают перезапуск активити, пока открыта камера
    private File beforeFile, afterFile, pendingPhotoFile;
    private boolean isBeforePhoto = true;

    private SignatureView signatureView;
    // Подпись одна на квартиру: просим только при галочке, иначе отчёт уходит без подписи
    private CheckBox cbAskSignature;
    private View signatureGroup;
    private TextView tvSignatureStatus;
    private Button btnSave;

    // id отчёта: повторная отправка после обрыва связи не создаёт дубль на сервере
    private String clientUuid;
    private boolean sending = false;

    // Ключ поля (например "apartment") -> блок "галочка + комментарий"
    private final Map<String, FieldComment> fieldComments = new LinkedHashMap<>();

    private static class FieldComment {
        final CheckBox toggle;
        final EditText input;

        FieldComment(CheckBox toggle, EditText input) {
            this.toggle = toggle;
            this.input = input;
        }

        String getValue() {
            return toggle.isChecked() ? input.getText().toString() : "";
        }
    }

    private int houseId;
    private String presetDeviceType, presetActionType;
    // Hooldus: дом не из списка, адрес вписан вручную; отчёт уходит в /insert_hooldus
    private String maintenanceKind, maintenanceAddress;

    private boolean isMaintenance() {
        return maintenanceKind != null;
    }

    private ActivityResultLauncher<android.content.Intent> scanLauncher;

    // Подпись на весь экран: SignatureActivity кладёт картинку в файл, мы переносим её в маленькое поле
    private final ActivityResultLauncher<android.content.Intent> largeSignatureLauncher =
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
        setContentView(R.layout.activity_main);

        if (savedInstanceState != null) {
            beforeFile = fileOrNull(savedInstanceState.getString("before_file"));
            afterFile = fileOrNull(savedInstanceState.getString("after_file"));
            pendingPhotoFile = fileOrNull(savedInstanceState.getString("pending_file"));
            isBeforePhoto = savedInstanceState.getBoolean("is_before", true);
            clientUuid = savedInstanceState.getString("client_uuid");
        }
        if (clientUuid == null) {
            clientUuid = UUID.randomUUID().toString();
        }

        View mainScroll = findViewById(R.id.mainScroll);
        final int initialPaddingLeft = mainScroll.getPaddingLeft();
        final int initialPaddingTop = mainScroll.getPaddingTop();
        final int initialPaddingRight = mainScroll.getPaddingRight();
        final int initialPaddingBottom = mainScroll.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(mainScroll, (view, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(
                    initialPaddingLeft + systemBars.left,
                    initialPaddingTop + systemBars.top,
                    initialPaddingRight + systemBars.right,
                    initialPaddingBottom + systemBars.bottom
            );
            return insets;
        });
        ViewCompat.requestApplyInsets(mainScroll);

        etApartment = findViewById(R.id.etApartment);
        etQrId = findViewById(R.id.etQrId);
        etLastReading = findViewById(R.id.etLastReading);
        etKitchenComment = findViewById(R.id.etKitchenComment);
        etBathroomComment = findViewById(R.id.etBathroomComment);
        etAllocatorLocationComment = findViewById(R.id.etAllocatorLocationComment);
        etAllocatorComment = findViewById(R.id.etAllocatorComment);
        etRadiatorTypeOther = findViewById(R.id.etRadiatorTypeOther);
        etRadiatorPanelTypeOther = findViewById(R.id.etRadiatorPanelTypeOther);
        etRadiatorWidthOther = findViewById(R.id.etRadiatorWidthOther);
        etRadiatorDepthOther = findViewById(R.id.etRadiatorDepthOther);
        etRadiatorHeightOther = findViewById(R.id.etRadiatorHeightOther);
        etRadiatorLengthOther = findViewById(R.id.etRadiatorLengthOther);
        etPhotoBeforeComment = findViewById(R.id.etPhotoBeforeComment);
        etPhotoAfterComment = findViewById(R.id.etPhotoAfterComment);
        tvHouse = findViewById(R.id.tvHouse);

        rgDeviceType = findViewById(R.id.rgDeviceType);
        rgAction = findViewById(R.id.rgAction);
        rgDNType = findViewById(R.id.rgDNType);
        rgWaterType = findViewById(R.id.rgWaterType);
        rgSize = findViewById(R.id.rgSize);
        rgAllocatorLocation = findViewById(R.id.rgAllocatorLocation);

        cbKitchenFloor = findViewById(R.id.cbKitchenFloor);
        cbKitchenCeiling = findViewById(R.id.cbKitchenCeiling);
        cbBathroomFloor = findViewById(R.id.cbBathroomFloor);
        cbBathroomCeiling = findViewById(R.id.cbBathroomCeiling);
        // Põrand и Lagi — только в одной комнате: отметка в кухне снимает её в ванной и наоборот
        makeExclusive(cbKitchenFloor, cbBathroomFloor);
        makeExclusive(cbKitchenCeiling, cbBathroomCeiling);

        spRadiatorType = findViewById(R.id.spRadiatorType);
        spRadiatorPanelType = findViewById(R.id.spRadiatorPanelType);
        spRadiatorWidth = findViewById(R.id.spRadiatorWidth);
        spRadiatorDepth = findViewById(R.id.spRadiatorDepth);
        spRadiatorHeight = findViewById(R.id.spRadiatorHeight);
        spRadiatorLength = findViewById(R.id.spRadiatorLength);

        waterMeterSection = findViewById(R.id.waterMeterSection);
        allocatorSection = findViewById(R.id.allocatorSection);
        beforePhotoGroup = findViewById(R.id.beforePhotoGroup);
        lastReadingGroup = findViewById(R.id.lastReadingGroup);

        imgBefore = findViewById(R.id.imgBefore);
        imgAfter = findViewById(R.id.imgAfter);
        tvBeforePlaceholder = findViewById(R.id.tvBeforePlaceholder);
        tvAfterPlaceholder = findViewById(R.id.tvAfterPlaceholder);

        signatureView = findViewById(R.id.signatureView);
        cbAskSignature = findViewById(R.id.cbAskSignature);
        signatureGroup = findViewById(R.id.signatureGroup);
        tvSignatureStatus = findViewById(R.id.tvSignatureStatus);
        cbAskSignature.setOnCheckedChangeListener((button, checked) ->
                signatureGroup.setVisibility(checked ? View.VISIBLE : View.GONE));
        etApartment.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                updateSignatureStatus();
            }
        });

        etRadiatorRibs = findViewById(R.id.etRadiatorRibs);
        radiatorRibsGroup = findViewById(R.id.radiatorRibsGroup);
        radiatorHeightGroup = findViewById(R.id.radiatorHeightGroup);
        radiatorPanelTypeGroup = findViewById(R.id.radiatorPanelTypeGroup);

        // Тип радиатора: «Muu» открывает поле, Malm / Alumiinium — рёбра вместо высоты
        spRadiatorType.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Object selected = parent.getItemAtPosition(position);
                boolean isOther = selected != null && getString(R.string.dim_other).equals(selected.toString());
                etRadiatorTypeOther.setVisibility(isOther ? View.VISIBLE : View.GONE);
                updateRadiatorTypeFields();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        selectDefaultRadiatorType();
        setupOtherToggle(spRadiatorPanelType, etRadiatorPanelTypeOther);
        setupOtherToggle(spRadiatorWidth, etRadiatorWidthOther);
        setupOtherToggle(spRadiatorDepth, etRadiatorDepthOther);
        setupOtherToggle(spRadiatorHeight, etRadiatorHeightOther);
        setupOtherToggle(spRadiatorLength, etRadiatorLengthOther);

        addFieldComment(rgDeviceType, "device_type");
        addFieldComment(rgAction, "action_type");
        addFieldComment(etApartment, "apartment");
        addFieldComment(findViewById(R.id.btnScan), "qr_id");
        addFieldComment(etLastReading, "last_reading");
        addFieldComment(rgDNType, "dn_type");
        addFieldComment(rgWaterType, "water_type");
        addFieldComment(rgSize, "size");
        addFieldComment(etRadiatorTypeOther, "radiator_type");
        addFieldComment(etRadiatorRibs, "radiator_ribs");
        addFieldComment(etRadiatorPanelTypeOther, "radiator_panel_type");
        addFieldComment(etRadiatorWidthOther, "radiator_width");
        addFieldComment(etRadiatorDepthOther, "radiator_depth");
        addFieldComment(etRadiatorHeightOther, "radiator_height");
        addFieldComment(etRadiatorLengthOther, "radiator_length");

        rgDeviceType.setOnCheckedChangeListener((group, checkedId) -> updateFormVisibility());
        rgAction.setOnCheckedChangeListener((group, checkedId) -> updateFormVisibility());
        updateFormVisibility();

        Button btnPhotoBefore = findViewById(R.id.btnPhotoBefore);
        Button btnPhotoAfter = findViewById(R.id.btnPhotoAfter);
        Button btnScan = findViewById(R.id.btnScan);
        btnSave = findViewById(R.id.btnSave);
        Button btnBack = findViewById(R.id.btnBackToList);
        Button btnClearSignature = findViewById(R.id.btnClearSignature);
        Button btnLargeSignature = findViewById(R.id.btnLargeSignature);

        // Назад (кнопка в форме и системная): заполненную форму не теряем без вопроса
        btnBack.setOnClickListener(v -> leaveForm());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                leaveForm();
            }
        });

        btnPhotoBefore.setOnClickListener(v -> {
            isBeforePhoto = true;
            openCamera();
        });

        btnPhotoAfter.setOnClickListener(v -> {
            isBeforePhoto = false;
            openCamera();
        });

        btnClearSignature.setOnClickListener(v -> signatureView.clear());
        btnLargeSignature.setOnClickListener(v ->
                largeSignatureLauncher.launch(SignatureActivity.intent(this, signatureView.getSignatureBitmap())));

        scanLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            String qr = result.getData() != null ? result.getData().getStringExtra(ScanActivity.EXTRA_RESULT) : null;
            if (qr != null) {
                String processed = QrParser.parse(qr);
                etQrId.setText(processed);
                etQrId.setError(null);
                Toast.makeText(this, "QR: " + processed, Toast.LENGTH_SHORT).show();
            }
        });

        btnScan.setOnClickListener(v -> startScan());
        btnSave.setOnClickListener(v -> sendPost());

        Button btnClear = findViewById(R.id.btnClear);
        // Красная кнопка прямо под «Salvesta» — без вопроса стирала фото и подпись от случайного нажатия
        btnClear.setOnClickListener(v -> {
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

        houseId = getIntent().getIntExtra("HOUSE_ID", -1);
        String houseAddress = getIntent().getStringExtra("HOUSE_ADDRESS");

        if (houseAddress != null) {
            tvHouse.setText(houseAddress);
        }

        // Задача из дашборда: тип и действие уже известны, выбирать вручную не нужно
        presetDeviceType = getIntent().getStringExtra("DEVICE_TYPE");
        presetActionType = getIntent().getStringExtra("ACTION_TYPE");
        if (presetDeviceType != null && presetActionType != null) {
            findViewById(R.id.cardDeviceType).setVisibility(View.GONE);
            findViewById(R.id.cardAction).setVisibility(View.GONE);
            renumberSections();
            tvHouse.setText(getString(R.string.house_with_task, houseAddress,
                    getString(House.taskLabelRes(presetDeviceType, presetActionType))));
            applyPresetTask();
        }

        // Hooldus: вода = водомер, тепло = распределитель; действие выбирают как обычно
        maintenanceKind = getIntent().getStringExtra(MaintenanceActivity.EXTRA_KIND);
        maintenanceAddress = getIntent().getStringExtra(MaintenanceActivity.EXTRA_ADDRESS);
        if (isMaintenance()) {
            boolean heat = MaintenanceActivity.KIND_HEAT.equals(maintenanceKind);
            presetDeviceType = heat ? House.DEVICE_ALLOCATOR : House.DEVICE_WATER_METER;
            findViewById(R.id.cardDeviceType).setVisibility(View.GONE);
            tvHouse.setText(getString(R.string.maintenance_form_header,
                    getString(heat ? R.string.maintenance_kind_heat : R.string.maintenance_kind_water),
                    maintenanceAddress));
            applyPresetTask();
            renumberSections();
        }

        // Имя монтажника — мельче адреса и задачи: это справка, а не заголовок
        String installer = InstallerPrefs.getName(this);
        if (!installer.isEmpty()) {
            SpannableStringBuilder header = new SpannableStringBuilder(tvHouse.getText()).append('\n');
            int start = header.length();
            header.append(getString(R.string.installer_label, installer));
            header.setSpan(new RelativeSizeSpan(0.6f), start, header.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            tvHouse.setText(header);
        }

        showPreview(imgBefore, tvBeforePlaceholder, beforeFile);
        showPreview(imgAfter, tvAfterPlaceholder, afterFile);
        updateSignatureStatus();
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        // Галочка восстанавливается системой после onCreate — подтягиваем поле подписи под неё
        signatureGroup.setVisibility(cbAskSignature.isChecked() ? View.VISIBLE : View.GONE);
        updateSignatureStatus();
    }

    private String apartmentKey() {
        return SignedApartments.key(houseId, isMaintenance() ? maintenanceAddress : null,
                etApartment.getText().toString());
    }

    // Подсказка под галочкой: расписался ли уже владелец этой квартиры сегодня
    private void updateSignatureStatus() {
        String apartment = etApartment.getText().toString().trim();
        String key = apartmentKey();
        if (key == null) {
            tvSignatureStatus.setText(R.string.signature_once_per_flat);
            tvSignatureStatus.setTextColor(ContextCompat.getColor(this, R.color.elder_text_muted));
        } else if (SignedApartments.isSignedToday(this, key)) {
            tvSignatureStatus.setText(getString(R.string.signature_flat_signed, apartment));
            tvSignatureStatus.setTextColor(ContextCompat.getColor(this, R.color.elder_success));
        } else {
            tvSignatureStatus.setText(getString(R.string.signature_flat_not_signed, apartment));
            tvSignatureStatus.setTextColor(ContextCompat.getColor(this, R.color.elder_text_muted));
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("before_file", beforeFile != null ? beforeFile.getPath() : null);
        outState.putString("after_file", afterFile != null ? afterFile.getPath() : null);
        outState.putString("pending_file", pendingPhotoFile != null ? pendingPhotoFile.getPath() : null);
        outState.putBoolean("is_before", isBeforePhoto);
        outState.putString("client_uuid", clientUuid);
    }

    private static void makeExclusive(CheckBox first, CheckBox second) {
        first.setOnCheckedChangeListener((button, checked) -> {
            if (checked) second.setChecked(false);
        });
        second.setOnCheckedChangeListener((button, checked) -> {
            if (checked) first.setChecked(false);
        });
    }

    private static File fileOrNull(String path) {
        return path != null ? new File(path) : null;
    }

    private void applyPresetTask() {
        if (presetDeviceType != null) {
            rgDeviceType.check(House.DEVICE_ALLOCATOR.equals(presetDeviceType)
                    ? R.id.rbAllocator : R.id.rbWaterMeter);
        }
        if (presetActionType != null) {
            rgAction.check(House.ACTION_REPLACE.equals(presetActionType)
                    ? R.id.rbReplace : R.id.rbInstall);
        }
    }

    // У отопления по умолчанию «Paneel»
    private void selectDefaultRadiatorType() {
        String panel = getString(R.string.radiator_type_panel);
        for (int i = 0; i < spRadiatorType.getCount(); i++) {
            if (panel.equals(String.valueOf(spRadiatorType.getItemAtPosition(i)))) {
                spRadiatorType.setSelection(i);
                break;
            }
        }
        updateRadiatorTypeFields();
    }

    private boolean isRibbedRadiator() {
        Object selected = spRadiatorType.getSelectedItem();
        String value = selected != null ? selected.toString() : "";
        return getString(R.string.radiator_type_cast_iron).equals(value)
                || getString(R.string.radiator_type_aluminium).equals(value);
    }

    private boolean isPanelRadiator() {
        Object selected = spRadiatorType.getSelectedItem();
        return selected != null && getString(R.string.radiator_type_panel).equals(selected.toString());
    }

    private void updateRadiatorTypeFields() {
        boolean ribbed = isRibbedRadiator();
        radiatorRibsGroup.setVisibility(ribbed ? View.VISIBLE : View.GONE);
        radiatorHeightGroup.setVisibility(ribbed ? View.GONE : View.VISIBLE);
        radiatorPanelTypeGroup.setVisibility(isPanelRadiator() ? View.VISIBLE : View.GONE);
    }

    private void setupOtherToggle(Spinner spinner, EditText otherField) {
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Object selected = parent.getItemAtPosition(position);
                boolean isOther = selected != null && getString(R.string.dim_other).equals(selected.toString());
                otherField.setVisibility(isOther ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    // Вставляет после anchor галочку "Lisa kommentaar", которая показывает поле комментария
    private void addFieldComment(View anchor, String key) {
        ViewGroup parent = (ViewGroup) anchor.getParent();
        int index = parent.indexOfChild(anchor);

        CheckBox toggle = new CheckBox(this);
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        toggleParams.topMargin = dp(8);
        toggle.setLayoutParams(toggleParams);
        toggle.setBackgroundResource(R.drawable.btn_selection_gray_rounded);
        toggle.setButtonTintList(ContextCompat.getColorStateList(this, R.color.elder_primary));
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        toggle.setPaddingRelative(dp(18), 0, 0, 0);
        toggle.setText(R.string.toggle_field_comment);
        toggle.setTextColor(ContextCompat.getColor(this, R.color.elder_text_muted));
        toggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);

        EditText input = new EditText(this);
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(80));
        inputParams.topMargin = dp(8);
        input.setLayoutParams(inputParams);
        input.setBackgroundResource(android.R.drawable.edit_text);
        input.setGravity(Gravity.TOP);
        input.setHint(R.string.hint_field_comment);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setPadding(dp(16), dp(16), dp(16), dp(16));
        input.setTextColor(ContextCompat.getColor(this, R.color.elder_text));
        input.setHintTextColor(ContextCompat.getColor(this, R.color.elder_text_muted));
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        input.setVisibility(View.GONE);

        toggle.setOnCheckedChangeListener((button, checked) -> {
            input.setVisibility(checked ? View.VISIBLE : View.GONE);
            if (checked) {
                input.requestFocus();
            }
        });

        parent.addView(toggle, index + 1);
        parent.addView(input, index + 2);
        fieldComments.put(key, new FieldComment(toggle, input));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void updateFormVisibility() {
        boolean isAllocator = rgDeviceType.getCheckedRadioButtonId() == R.id.rbAllocator;
        boolean isWaterMeter = rgDeviceType.getCheckedRadioButtonId() == R.id.rbWaterMeter;
        boolean isReplace = rgAction.getCheckedRadioButtonId() == R.id.rbReplace;

        waterMeterSection.setVisibility(isWaterMeter ? View.VISIBLE : View.GONE);
        allocatorSection.setVisibility(isAllocator ? View.VISIBLE : View.GONE);
        lastReadingGroup.setVisibility(isWaterMeter && isReplace ? View.VISIBLE : View.GONE);
        renumberSections();
    }

    // Нумерует только видимые разделы, чтобы не было пропусков (1, 2, 3...)
    private void renumberSections() {
        int[][] sections = {
                {R.id.tvSectionDeviceType, R.string.section_device_type},
                {R.id.tvSectionAction, R.string.section_action},
                {R.id.tvSectionApartment, R.string.section_apartment},
                {R.id.tvSectionPhotos, R.string.section_photos},
                {R.id.tvSectionOptions, R.string.section_options},
                {R.id.tvSectionSignature, R.string.section_signature},
        };
        int number = 1;
        for (int[] section : sections) {
            TextView title = findViewById(section[0]);
            if (isVisibleInForm(title)) {
                title.setText(getString(R.string.numbered_section, number++, getString(section[1])));
            }
        }
    }

    // View.isShown() не работает до прикрепления к окну, поэтому проверяем родителей сами
    private boolean isVisibleInForm(View view) {
        while (view != null) {
            if (view.getVisibility() != View.VISIBLE) return false;
            if (view.getId() == R.id.mainScroll) return true;
            view = view.getParent() instanceof View ? (View) view.getParent() : null;
        }
        return true;
    }

    private void startScan() {
        scanLauncher.launch(new android.content.Intent(this, ScanActivity.class));
    }

    private void openCamera() {
        // Приложение объявляет CAMERA, поэтому без разрешения системная камера не откроется
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
            return;
        }

        try {
            File dir = new File(getFilesDir(), "photos");
            if (!dir.exists() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
            pendingPhotoFile = new File(dir, (isBeforePhoto ? "before_" : "after_") + System.currentTimeMillis() + ".jpg");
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

        if (isBeforePhoto) {
            deleteQuietly(beforeFile);
            beforeFile = taken;
            showPreview(imgBefore, tvBeforePlaceholder, beforeFile);
        } else {
            deleteQuietly(afterFile);
            afterFile = taken;
            showPreview(imgAfter, tvAfterPlaceholder, afterFile);
        }
    }

    // Надпись «Siia ilmub foto eelvaade» — только пока фото нет, иначе она лежит поверх снимка
    private void showPreview(ImageView view, TextView placeholder, File file) {
        Bitmap preview = PhotoUtils.load(file, PhotoUtils.PREVIEW_MAX_SIDE);
        if (preview != null) {
            view.setImageBitmap(preview);
        } else {
            view.setImageDrawable(null);
        }
        placeholder.setVisibility(preview != null ? View.GONE : View.VISIBLE);
    }

    private boolean hasUnsavedData() {
        return !etApartment.getText().toString().trim().isEmpty()
                || !etQrId.getText().toString().trim().isEmpty()
                || !etLastReading.getText().toString().trim().isEmpty()
                || beforeFile != null || afterFile != null
                || signatureView.hasSignature();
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

    private static void deleteQuietly(File file) {
        if (file != null && file.exists() && !file.delete()) {
            Log.w("CAMERA", "Cannot delete " + file);
        }
    }

    private void clearForm() {
        etApartment.setText("");
        etQrId.setText("");
        etLastReading.setText("");
        etKitchenComment.setText("");
        etBathroomComment.setText("");
        etAllocatorLocationComment.setText("");
        etAllocatorComment.setText("");
        etRadiatorTypeOther.setText("");
        etRadiatorPanelTypeOther.setText("");
        etRadiatorWidthOther.setText("");
        etRadiatorDepthOther.setText("");
        etRadiatorHeightOther.setText("");
        etRadiatorLengthOther.setText("");
        etRadiatorRibs.setText("");
        etPhotoBeforeComment.setText("");
        etPhotoAfterComment.setText("");
        etApartment.setError(null);
        etQrId.setError(null);

        rgDeviceType.clearCheck();
        rgAction.clearCheck();
        applyPresetTask();
        rgDNType.clearCheck();
        rgWaterType.clearCheck();
        rgSize.clearCheck();
        rgAllocatorLocation.clearCheck();

        cbKitchenFloor.setChecked(false);
        cbKitchenCeiling.setChecked(false);
        cbBathroomFloor.setChecked(false);
        cbBathroomCeiling.setChecked(false);

        selectDefaultRadiatorType();
        spRadiatorPanelType.setSelection(0);
        spRadiatorWidth.setSelection(0);
        spRadiatorDepth.setSelection(0);
        spRadiatorHeight.setSelection(0);
        spRadiatorLength.setSelection(0);
        etRadiatorTypeOther.setVisibility(View.GONE);
        etRadiatorPanelTypeOther.setVisibility(View.GONE);
        etRadiatorWidthOther.setVisibility(View.GONE);
        etRadiatorDepthOther.setVisibility(View.GONE);
        etRadiatorHeightOther.setVisibility(View.GONE);
        etRadiatorLengthOther.setVisibility(View.GONE);

        for (FieldComment comment : fieldComments.values()) {
            comment.input.setText("");
            comment.toggle.setChecked(false);
        }

        deleteQuietly(beforeFile);
        deleteQuietly(afterFile);
        beforeFile = null;
        afterFile = null;
        showPreview(imgBefore, tvBeforePlaceholder, null);
        showPreview(imgAfter, tvAfterPlaceholder, null);

        signatureView.clear();
        cbAskSignature.setChecked(false);
        updateSignatureStatus();

        // Новый отчёт — новый id
        clientUuid = UUID.randomUUID().toString();

        updateFormVisibility();
    }

    private void sendPost() {
        if (sending) return;

        // Обязательное: без этого отчёт в дашборде бесполезен
        if (rgDeviceType.getCheckedRadioButtonId() == -1) {
            showError(rgDeviceType, getString(R.string.error_device_type));
            return;
        }
        if (rgAction.getCheckedRadioButtonId() == -1) {
            showError(rgAction, getString(R.string.error_action));
            return;
        }
        if (etApartment.getText().toString().trim().isEmpty()) {
            etApartment.setError(getString(R.string.error_apartment));
            showError(etApartment, getString(R.string.error_apartment));
            return;
        }
        if (etQrId.getText().toString().trim().isEmpty()) {
            etQrId.setError(getString(R.string.error_qr));
            showError(etQrId, getString(R.string.error_qr));
            return;
        }

        // Не обязательное, но обычно забывают случайно — переспрашиваем
        boolean isReplace = rgAction.getCheckedRadioButtonId() == R.id.rbReplace;
        boolean isWaterMeter = rgDeviceType.getCheckedRadioButtonId() == R.id.rbWaterMeter;
        List<String> warnings = new ArrayList<>();
        // «До» — и при установке: на месте всегда что-то было (старый прибор, труба, радиатор)
        if (beforeFile == null) warnings.add(getString(R.string.warn_photo_before));
        if (afterFile == null) warnings.add(getString(R.string.warn_photo_after));
        if (isReplace && isWaterMeter && etLastReading.getText().toString().trim().isEmpty()) {
            warnings.add(getString(R.string.warn_last_reading));
        }
        // Без галочки подпись не просим: она одна на квартиру и берётся у другого прибора
        if (cbAskSignature.isChecked() && !signatureView.hasSignature()) {
            warnings.add(getString(R.string.warn_signature));
        }

        if (warnings.isEmpty()) {
            doSend();
        } else {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.warn_title)
                    .setMessage("• " + TextUtils.join("\n• ", warnings))
                    .setPositiveButton(R.string.btn_send_anyway, (dialog, which) -> doSend())
                    .setNegativeButton(R.string.btn_cancel, null)
                    .show();
        }
    }

    private void showError(View field, String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        field.getParent().requestChildFocus(field, field);
        field.requestFocus();
    }

    // Значения формы читаем в UI-потоке; в фоне — только фото и сеть
    private Map<String, String> collectFormData() {
        boolean isAllocator = rgDeviceType.getCheckedRadioButtonId() == R.id.rbAllocator;
        boolean isReplace = rgAction.getCheckedRadioButtonId() == R.id.rbReplace;

        // Не выбрано — пусто, а не значение по умолчанию (раньше всегда уходило DN15 / külm)
        String dnType = "";
        if (rgDNType.getCheckedRadioButtonId() == R.id.rgDN15) dnType = "15";
        if (rgDNType.getCheckedRadioButtonId() == R.id.rgDN20) dnType = "20";

        String waterType = "";
        if (rgWaterType.getCheckedRadioButtonId() == R.id.rbCold) waterType = "1"; // külm
        if (rgWaterType.getCheckedRadioButtonId() == R.id.rbHot) waterType = "2";  // soe

        Map<String, String> data = new LinkedHashMap<>();
        if (isMaintenance()) {
            data.put("kind", maintenanceKind);
            data.put("address", maintenanceAddress);
        } else {
            data.put("house_id", String.valueOf(houseId));
        }
        data.put("client_uuid", clientUuid);
        data.put("installer", InstallerPrefs.getName(this));
        data.put("device_type", isAllocator ? House.DEVICE_ALLOCATOR : House.DEVICE_WATER_METER);
        data.put("action_type", isReplace ? House.ACTION_REPLACE : House.ACTION_INSTALL);
        data.put("apartment", etApartment.getText().toString().trim());
        data.put("qr_id", etQrId.getText().toString().trim());
        data.put("last_reading", isReplace ? etLastReading.getText().toString().trim() : "");
        data.put("dn_type", dnType);
        data.put("water_type", waterType);
        data.put("size", getSelectedText(rgSize));
        data.put("kitchen_floor", cbKitchenFloor.isChecked() ? "1" : "0");
        data.put("kitchen_ceiling", cbKitchenCeiling.isChecked() ? "1" : "0");
        data.put("kitchen_comment", etKitchenComment.getText().toString());
        data.put("bathroom_floor", cbBathroomFloor.isChecked() ? "1" : "0");
        data.put("bathroom_ceiling", cbBathroomCeiling.isChecked() ? "1" : "0");
        data.put("bathroom_comment", etBathroomComment.getText().toString());
        data.put("allocator_location", getSelectedText(rgAllocatorLocation));
        data.put("allocator_location_comment", etAllocatorLocationComment.getText().toString());
        data.put("radiator_type", getSpinnerValue(spRadiatorType, etRadiatorTypeOther));
        data.put("radiator_panel_type", isPanelRadiator() ? getSpinnerValue(spRadiatorPanelType, etRadiatorPanelTypeOther) : "");
        data.put("radiator_width", getSpinnerValue(spRadiatorWidth, etRadiatorWidthOther));
        data.put("radiator_depth", getSpinnerValue(spRadiatorDepth, etRadiatorDepthOther));
        boolean ribbed = isRibbedRadiator();
        data.put("radiator_ribs", ribbed ? etRadiatorRibs.getText().toString().trim() : "");
        data.put("radiator_height", ribbed ? "" : getSpinnerValue(spRadiatorHeight, etRadiatorHeightOther));
        data.put("radiator_length", getSpinnerValue(spRadiatorLength, etRadiatorLengthOther));
        data.put("allocator_comment", etAllocatorComment.getText().toString());
        data.put("photo_before_comment", etPhotoBeforeComment.getText().toString());
        data.put("photo_after_comment", etPhotoAfterComment.getText().toString());
        for (Map.Entry<String, FieldComment> entry : fieldComments.entrySet()) {
            data.put(entry.getKey() + "_comment", entry.getValue().getValue());
        }
        return data;
    }

    private void doSend() {
        if (sending) return;
        setSending(true);

        final Map<String, String> data = collectFormData();
        final File before = beforeFile;
        final File after = afterFile;
        // Нарисованная подпись без галочки не уходит: галочку сняли — значит, подпись не нужна
        final boolean withSignature = cbAskSignature.isChecked() && signatureView.hasSignature();
        final String signatureImage = withSignature
                ? PhotoUtils.toBase64Jpeg(signatureView.getSignatureBitmap()) : "";
        final String signedApartmentKey = withSignature ? apartmentKey() : null;

        new Thread(() -> {
            int responseCode = -1;
            String validationError = null;
            boolean ok = false;

            try {
                data.put("photo_before", PhotoUtils.toBase64Jpeg(PhotoUtils.load(before, PhotoUtils.UPLOAD_MAX_SIDE)));
                data.put("photo_after", PhotoUtils.toBase64Jpeg(PhotoUtils.load(after, PhotoUtils.UPLOAD_MAX_SIDE)));
                data.put("signature", signatureImage);

                StringBuilder body = new StringBuilder();
                for (Map.Entry<String, String> entry : data.entrySet()) {
                    if (body.length() > 0) body.append('&');
                    body.append(entry.getKey()).append('=')
                            .append(URLEncoder.encode(entry.getValue() != null ? entry.getValue() : "", "UTF-8"));
                }

                URL url = new URL(ServerConfig.BASE_URL
                        + (isMaintenance() ? "/insert_hooldus" : "/insert_dev_data"));
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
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
                Log.d("POST", "Response " + responseCode + ": "
                        + (response.length() > 300 ? response.substring(0, 300) : response));

                if (responseCode == 200) {
                    ok = "ok".equals(new JSONObject(response).optString("status"));
                } else if (responseCode == 422) {
                    validationError = firstValidationError(response);
                }
            } catch (Exception e) {
                Log.e("POST_ERROR", "Send error", e);
            }

            final boolean success = ok;
            final int code = responseCode;
            final String message = validationError;
            if (ok) {
                // Отмечаем и тогда, когда форму уже закрыли: подпись на сервере есть
                SignedApartments.markSigned(getApplicationContext(), signedApartmentKey);
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                setSending(false);
                if (success) {
                    Toast.makeText(this, isMaintenance() ? R.string.maintenance_sent_cleared
                            : R.string.save_success_cleared, Toast.LENGTH_LONG).show();
                    clearForm();
                    findViewById(R.id.mainScroll).scrollTo(0, 0);
                } else if (message != null) {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                } else if (code > 0) {
                    Toast.makeText(this, getString(R.string.server_error_code, code), Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, R.string.send_error_kept, Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    private void setSending(boolean value) {
        sending = value;
        btnSave.setEnabled(!value);
        btnSave.setText(value ? R.string.sending : R.string.btn_save);
    }

    private static String readAll(InputStream stream) throws IOException {
        if (stream == null) return "";
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                result.append(line);
            }
        }
        return result.toString();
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

    private String getSelectedText(RadioGroup group) {
        int id = group.getCheckedRadioButtonId();
        if (id == -1) return "";
        RadioButton rb = findViewById(id);
        return AppLanguage.toServerValue(this, rb.getText().toString());
    }

    private String getSpinnerValue(Spinner spinner, EditText otherField) {
        Object selected = spinner.getSelectedItem();
        String value = selected != null ? selected.toString() : "";
        if (getString(R.string.not_selected).equals(value)) {
            return "";
        }
        if (getString(R.string.dim_other).equals(value)) {
            return otherField.getText().toString();
        }
        return AppLanguage.toServerValue(this, value);
    }
}
