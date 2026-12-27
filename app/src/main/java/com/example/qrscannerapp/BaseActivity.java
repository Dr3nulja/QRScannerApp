package com.example.qrscannerapp;

import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

/** Общий предок экранов: применяет выбранный размер шрифта (FontSize). */
public abstract class BaseActivity extends AppCompatActivity {

    // Однострочное поле при крупном шрифте растёт до стольких строк, а не обрезает подсказку
    private static final int SINGLE_LINE_FIELD_MAX_LINES = 4;

    private int fontStep;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(FontSize.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        fontStep = FontSize.getStep(this);
    }

    @Override
    public void onContentChanged() {
        super.onContentChanged();
        wrapSingleLineFields(getWindow().getDecorView());
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Шрифт сменили на другом экране — этот перерисовываем, когда к нему вернулись
        if (fontStep != FontSize.getStep(this)) {
            recreate();
        }
    }

    /**
     * Однострочное поле (inputType="text"/"number") прокручивает текст вбок, и длинная
     * подсказка («Введите номер QR-кода вручную») при крупном шрифте обрезается.
     * Разрешаем перенос на следующую строку. Тип ввода не меняется: Enter на клавиатуре
     * по-прежнему переходит к следующему полю, а не вставляет перевод строки.
     */
    private static void wrapSingleLineFields(View view) {
        if (view instanceof EditText) {
            EditText field = (EditText) view;
            if ((field.getInputType() & InputType.TYPE_TEXT_FLAG_MULTI_LINE) == 0) {
                field.setHorizontallyScrolling(false);
                field.setMaxLines(SINGLE_LINE_FIELD_MAX_LINES);
            }
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            if (isRowOfChoices(group)) {
                stackIfWordsBreak((LinearLayout) group);
            }
            for (int i = 0; i < group.getChildCount(); i++) {
                wrapSingleLineFields(group.getChildAt(i));
            }
        }
    }

    // Ряд вариантов («Вода | Отопление»): горизонтальный, внутри только радиокнопки/галочки
    private static boolean isRowOfChoices(ViewGroup group) {
        if (!(group instanceof LinearLayout)
                || ((LinearLayout) group).getOrientation() != LinearLayout.HORIZONTAL
                || group.getChildCount() < 2) {
            return false;
        }
        for (int i = 0; i < group.getChildCount(); i++) {
            if (!(group.getChildAt(i) instanceof CompoundButton)) return false;
        }
        return true;
    }

    /**
     * При крупном шрифте в половину ширины не влезает слово («Отоплени-е»).
     * Когда ряд впервые показан, проверяем: если слово разорвано — ставим варианты
     * друг под другом на всю ширину. Скрытый ряд проверяется, когда его покажут.
     */
    private static void stackIfWordsBreak(LinearLayout row) {
        row.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                for (int i = 0; i < row.getChildCount(); i++) {
                    if (row.getChildAt(i).getWidth() == 0) return; // ещё не показан
                }
                row.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                for (int i = 0; i < row.getChildCount(); i++) {
                    if (breaksWord((TextView) row.getChildAt(i))) {
                        stack(row);
                        return;
                    }
                }
            }
        });
    }

    private static boolean breaksWord(TextView view) {
        Layout layout = view.getLayout();
        CharSequence text = view.getText();
        if (layout == null) return false;
        for (int line = 0; line < layout.getLineCount() - 1; line++) {
            int end = layout.getLineEnd(line);
            if (end <= 0 || end >= text.length()) continue;
            if (Character.isLetterOrDigit(text.charAt(end - 1)) && Character.isLetterOrDigit(text.charAt(end))) {
                return true;
            }
        }
        return false;
    }

    private static void stack(LinearLayout row) {
        int gap = Math.round(12 * row.getResources().getDisplayMetrics().density);
        row.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) child.getLayoutParams();
            params.width = ViewGroup.LayoutParams.MATCH_PARENT;
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            params.weight = 0;
            params.setMarginStart(0);
            params.setMarginEnd(0);
            params.leftMargin = 0;
            params.rightMargin = 0;
            params.topMargin = i == 0 ? 0 : gap;
            child.setLayoutParams(params);
        }
    }
}
