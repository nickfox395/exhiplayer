package com.exhiplayer.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    static final int PAGE = Color.rgb(16, 25, 29);
    static final int CARD = Color.rgb(22, 35, 40);
    static final int OUTLINE = Color.rgb(44, 62, 68);
    static final int FIELD = Color.rgb(13, 23, 27);
    static final int TITLE = Color.rgb(236, 245, 245);
    static final int MUTED = Color.rgb(173, 192, 197);
    static final int ACCENT = Color.rgb(168, 235, 210);
    static final int SELECTED = Color.rgb(33, 61, 58);
    static final int ERROR = Color.rgb(255, 177, 159);
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private Ui() {}

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    static LinearLayout row(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    static TextView text(Context context, CharSequence value, int size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    static Button button(Context context, int label, boolean primary) {
        Button button = new Button(context);
        button.setText(label);
        button.setTextSize(14);
        button.setAllCaps(false);
        button.setTextColor(new ColorStateList(
                new int[][] {new int[] {-android.R.attr.state_enabled}, new int[] {}},
                new int[] {MUTED, primary ? PAGE : ACCENT}));
        button.setGravity(Gravity.CENTER);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(context, 46));
        button.setMinimumHeight(dp(context, 46));
        button.setPadding(dp(context, 13), 0, dp(context, 13), 0);
        button.setStateListAnimator(null);
        button.setBackground(ripple(context, primary ? ACCENT : CARD, primary ? 0 : OUTLINE, 12));
        return button;
    }

    static void showRemoteFocus(View view, int radius) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_focused}, focusBorder(view.getContext(), radius));
        states.addState(new int[] {}, new ColorDrawable(Color.TRANSPARENT));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) view.setDefaultFocusHighlightEnabled(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Drawable foreground = view.getForeground();
            view.setForeground(foreground == null ? states
                    : new LayerDrawable(new Drawable[] {foreground, states}));
        } else {
            Drawable background = view.getBackground();
            view.setBackground(background == null ? states
                    : new LayerDrawable(new Drawable[] {background, states}));
        }
    }

    static GradientDrawable focusBorder(Context context, int radius) {
        GradientDrawable drawable = box(context, 0x1AFFFFFF, 0, radius);
        drawable.setStroke(dp(context, 3), Color.WHITE);
        return drawable;
    }

    static GradientDrawable box(Context context, int color, int stroke, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(context, radius));
        if (stroke != 0) drawable.setStroke(dp(context, 1), stroke);
        return drawable;
    }

    static RippleDrawable ripple(Context context, int color, int stroke, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x30A8EBD2),
                box(context, color, stroke, radius), box(context, Color.WHITE, 0, radius));
    }

    static void padding(View view, int horizontal, int vertical) {
        vPadding(view, horizontal, vertical, vertical);
    }

    static void vPadding(View view, int horizontal, int top, int bottom) {
        Context context = view.getContext();
        int side = dp(context, horizontal);
        view.setPadding(side, dp(context, top), side, dp(context, bottom));
    }

    static void gap(LinearLayout parent, int size) {
        int space = dp(parent.getContext(), size);
        View view = new View(parent.getContext());
        if (parent.getOrientation() == LinearLayout.VERTICAL) parent.addView(view, 1, space);
        else parent.addView(view, space, 1);
    }
}
