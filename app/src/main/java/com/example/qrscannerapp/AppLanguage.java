package com.example.qrscannerapp;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.ConfigurationCompat;
import androidx.core.os.LocaleListCompat;

import java.util.Locale;

/**
 * Язык интерфейса: эстонский (по умолчанию, values/) или русский (values-ru/).
 * Выбор хранит AppCompat (autoStoreLocales в манифесте), он переживает перезапуск приложения.
 */
public final class AppLanguage {
    public static final String ET = "et";
    public static final String RU = "ru";

    // Строки, чей текст уходит на сервер как значение поля (радиокнопки, выпадающие списки)
    private static final int[] SERVER_OPTION_STRINGS = {
            R.string.location_kitchen,
            R.string.location_room_1,
            R.string.location_room_2,
            R.string.location_room_3,
            R.string.location_room_4,
            R.string.radiator_type_panel,
            R.string.radiator_type_cast_iron,
            R.string.radiator_type_aluminium,
            R.string.radiator_type_iron,
            R.string.dim_other,
    };

    private AppLanguage() {
    }

    /** Язык, на котором сейчас показан экран: "et" или "ru". */
    public static String current(Context context) {
        Locale locale = ConfigurationCompat.getLocales(context.getResources().getConfiguration()).get(0);
        return locale != null && RU.equals(locale.getLanguage()) ? RU : ET;
    }

    /** Переключает язык всего приложения; открытые экраны пересоздаются сами. */
    public static void set(String language) {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language));
    }

    /**
     * Сайт и отчёты ждут эстонские значения («Köök», «Malm»…), поэтому текст,
     * выбранный в русском интерфейсе, переводим обратно перед отправкой.
     */
    public static String toServerValue(Context context, String shown) {
        if (shown == null || shown.isEmpty() || ET.equals(current(context))) return shown;
        Resources estonian = estonianResources(context);
        for (int id : SERVER_OPTION_STRINGS) {
            if (context.getString(id).equals(shown)) {
                return estonian.getString(id);
            }
        }
        return shown;
    }

    private static Resources estonianResources(Context context) {
        Configuration config = new Configuration(context.getResources().getConfiguration());
        config.setLocale(Locale.forLanguageTag(ET));
        return context.createConfigurationContext(config).getResources();
    }
}
