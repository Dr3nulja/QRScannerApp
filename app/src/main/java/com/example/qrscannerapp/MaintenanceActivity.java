package com.example.qrscannerapp;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

// Hooldus, шаг 1: что обслуживаем + адрес вручную. Вода и тепло — обычная форма (MainActivity),
// пломбы и термостат — короткая (HooldusFormActivity). Обе шлют в /insert_hooldus
public class MaintenanceActivity extends BaseActivity {

    public static final String EXTRA_KIND = "MAINTENANCE_KIND";
    public static final String EXTRA_ADDRESS = "MAINTENANCE_ADDRESS";

    public static final String KIND_WATER = "water";
    public static final String KIND_HEAT = "heat";
    public static final String KIND_SEALS = "seals";
    public static final String KIND_THERMOSTAT = "thermostat";

    /** Название вида Hooldus для заголовков. */
    public static int kindLabelRes(String kind) {
        if (KIND_HEAT.equals(kind)) return R.string.maintenance_kind_heat;
        if (KIND_SEALS.equals(kind)) return R.string.maintenance_kind_seals;
        if (KIND_THERMOSTAT.equals(kind)) return R.string.maintenance_kind_thermostat;
        return R.string.maintenance_kind_water;
    }

    private RadioGroup rgKind;
    private EditText etAddress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_maintenance);

        View root = findViewById(R.id.maintenanceScroll);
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

        rgKind = findViewById(R.id.rgMaintenanceKind);
        etAddress = findViewById(R.id.etMaintenanceAddress);

        TextView tvInstaller = findViewById(R.id.tvMaintenanceInstaller);
        tvInstaller.setText(getString(R.string.installer_label, InstallerPrefs.getName(this)));

        findViewById(R.id.btnMaintenanceBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnMaintenanceNext).setOnClickListener(v -> openForm());
    }

    private void openForm() {
        int checked = rgKind.getCheckedRadioButtonId();
        if (checked == -1) {
            Toast.makeText(this, R.string.error_maintenance_kind, Toast.LENGTH_SHORT).show();
            return;
        }
        String address = etAddress.getText().toString().trim();
        if (address.isEmpty()) {
            etAddress.setError(getString(R.string.error_maintenance_address));
            etAddress.requestFocus();
            return;
        }

        String kind;
        if (checked == R.id.rbMaintenanceHeat) kind = KIND_HEAT;
        else if (checked == R.id.rbMaintenanceSeals) kind = KIND_SEALS;
        else if (checked == R.id.rbMaintenanceThermostat) kind = KIND_THERMOSTAT;
        else kind = KIND_WATER;

        // Экран остаётся под формой: «назад» из формы вернёт сюда с тем же адресом
        if (KIND_SEALS.equals(kind) || KIND_THERMOSTAT.equals(kind)) {
            startActivity(HooldusFormActivity.intent(this, kind, address));
            return;
        }
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(EXTRA_KIND, kind);
        intent.putExtra(EXTRA_ADDRESS, address);
        startActivity(intent);
    }
}
