package com.example.qrscannerapp;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

/**
 * Размер шрифта приложения: ползунок в шапке списка домов.
 * Все размеры в разметке заданы в sp, поэтому умножаем fontScale — пропорции
 * (заголовок крупнее текста) сохраняются. Системная настройка телефона учитывается.
 */
public final class FontSize {

    // Шаги ползунка. Шрифт приложения уже крупный, больше 150% не влезает в кнопки
    public static final float[] STEPS = {1.0f, 1.15f, 1.3f, 1.5f};
    // Вместе с увеличенным шрифтом в настройках телефона — не больше, чем Android позволяет сам
    private static final float MAX_TOTAL_SCALE = 2.0f;

    private static final String PREFS = "display";
    private static final String KEY_STEP = "font_step";

    private FontSize() {
    }

    /** Номер шага: 0 — обычный шрифт. */
    public static int getStep(Context context) {
        int step = prefs(context).getInt(KEY_STEP, 0);
        return Math.max(0, Math.min(STEPS.length - 1, step));
    }

    public static void setStep(Context context, int step) {
        prefs(context).edit().putInt(KEY_STEP, step).apply();
    }

    public static int percent(int step) {
        return Math.round(STEPS[step] * 100);
    }

    /** Контекст экрана с выбранным шрифтом; для обычного — тот же контекст. */
    public static Context wrap(Context base) {
        int step = getStep(base);
        if (step == 0) return base;
        Configuration config = new Configuration(base.getResources().getConfiguration());
        float system = config.fontScale > 0 ? config.fontScale : 1f;
        config.fontScale = Math.max(system, Math.min(system * STEPS[step], MAX_TOTAL_SCALE));
        return base.createConfigurationContext(config);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
