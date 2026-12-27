package com.example.qrscannerapp;

import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.slider.Slider;

/** Настройки (шестерёнка на главном экране): язык и размер шрифта. */
public class SettingsActivity extends BaseActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        View root = findViewById(R.id.settingsScroll);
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

        findViewById(R.id.btnSettingsBack).setOnClickListener(v -> finish());
        setupLanguageToggle();
        setupFontSlider();
    }

    // EST / RUS: выбор сохраняется, все экраны сразу перерисовываются на новом языке
    private void setupLanguageToggle() {
        MaterialButtonToggleGroup toggle = findViewById(R.id.languageToggle);
        toggle.check(AppLanguage.RU.equals(AppLanguage.current(this)) ? R.id.btnLangRu : R.id.btnLangEt);
        toggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            String language = checkedId == R.id.btnLangRu ? AppLanguage.RU : AppLanguage.ET;
            if (!language.equals(AppLanguage.current(this))) {
                AppLanguage.set(language);
            }
        });
    }

    // Пока палец на ползунке — меняется только пример; отпустили — перерисовывается весь экран
    private void setupFontSlider() {
        Slider slider = findViewById(R.id.fontSlider);
        TextView percent = findViewById(R.id.tvFontPercent);
        TextView sample = findViewById(R.id.tvFontSample);

        final int current = FontSize.getStep(this);
        final float sampleSizePx = sample.getTextSize();

        slider.setValueTo(FontSize.STEPS.length - 1);
        slider.setValue(current);
        percent.setText(getString(R.string.font_size_percent, FontSize.percent(current)));

        slider.addOnChangeListener((s, value, fromUser) -> {
            int step = Math.round(value);
            percent.setText(getString(R.string.font_size_percent, FontSize.percent(step)));
            sample.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    sampleSizePx * FontSize.STEPS[step] / FontSize.STEPS[current]);
        });
        slider.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(@NonNull Slider s) {
            }

            @Override
            public void onStopTrackingTouch(@NonNull Slider s) {
                int step = Math.round(s.getValue());
                if (step != FontSize.getStep(SettingsActivity.this)) {
                    FontSize.setStep(SettingsActivity.this, step);
                    recreate();
                }
            }
        });
    }
}
