package com.example.qrscannerapp;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Номер прибора из отсканированного кода.
 */
public final class QrParser {

    // Водомер Apator Naxom: «8APA1A10597091LC2507» — 6 знаков префикса, 8 цифр номера, LC + дата партии
    private static final Pattern NAXOM = Pattern.compile("^\\d[A-Z]{3}\\d[A-Z](\\d{8})(?:LC\\d*)?$");

    // Поле серийного номера «+S…» (идентификаторы данных ANSI MH10.8.2: P — модель, 12D — дата, S — серийный номер).
    // Поля разделяются «+» или невидимым GS (код 0x1D) — так DataMatrix пишут по стандарту
    private static final Pattern SERIAL_FIELD =
            Pattern.compile("[+\\u001D]S([0-9A-Za-z]+)(?=[+\\u001D\\u001E\\u0004]|$)");

    private QrParser() {
    }

    public static String parse(String qr) {
        if (qr == null) return null;
        String code = qr.trim();

        // Коды из полей ANSI (Qundis, Siemens…): серийный номер — поле «S».
        // Раньше правила E-ITN: в модели бывают «-» и «/» («1PS55562-F128+…»)
        // «PWME5010N0011 00V00+10VLSE+12D20230607+9D2023+5D3112+S51768820» -> «51768820»
        Matcher serial = SERIAL_FIELD.matcher(code);
        if (serial.find()) {
            return serial.group(1);
        }

        // Распределитель E-ITN: «0101-00108732/0623» -> «00108732»
        if (code.contains("-") && code.contains("/")) {
            int dashIndex = code.indexOf('-');
            int slashIndex = code.indexOf('/');
            if (dashIndex < slashIndex) {
                return code.substring(dashIndex + 1, slashIndex);
            }
            return code;
        }

        // Водомер Apator: последние 8 цифр номера, без префикса и хвоста LC
        Matcher naxom = NAXOM.matcher(code.toUpperCase());
        if (naxom.matches()) {
            return naxom.group(1);
        }

        // Старый формат: номер с 7-го знака, если начинается на 1083
        if (code.length() > 6 && code.substring(6).startsWith("1083")) {
            return code.substring(6);
        }
        return code;
    }
}
