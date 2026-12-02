package com.example.qrscannerapp;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Квартиры, где владелец уже расписался сегодня с этого телефона.
 * Подпись одна на квартиру: сайт показывает её у всех отчётов квартиры,
 * а здесь — только подсказка монтажнику, что просить подпись ещё раз не нужно.
 */
public final class SignedApartments {

    private static final String PREFS = "signed_apartments";
    private static final String KEY = "today";

    private SignedApartments() {
    }

    /**
     * Ключ квартиры: дом из списка или адрес Hooldus + номер квартиры. null — квартира не введена
     */
    public static String key(int houseId, String maintenanceAddress, String apartment) {
        String flat = apartment == null ? "" : apartment.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
        if (flat.isEmpty()) return null;
        String place = maintenanceAddress != null
                ? "a:" + maintenanceAddress.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT)
                : "h:" + houseId;
        return place + "|" + flat;
    }

    public static boolean isSignedToday(Context context, String key) {
        return key != null && prefs(context).getStringSet(KEY, new HashSet<>()).contains(today() + "|" + key);
    }

    public static void markSigned(Context context, String key) {
        if (key == null) return;
        String today = today();
        Set<String> kept = new HashSet<>();
        // Вчерашние отметки не нужны — храним только сегодняшние
        for (String entry : prefs(context).getStringSet(KEY, new HashSet<>())) {
            if (entry.startsWith(today + "|")) kept.add(entry);
        }
        kept.add(today + "|" + key);
        prefs(context).edit().putStringSet(KEY, kept).apply();
    }

    private static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
