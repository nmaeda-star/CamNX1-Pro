package dev.nmaeda.nx1camera;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static dev.nmaeda.nx1camera.CameraUi.AMBER;
import static dev.nmaeda.nx1camera.FilmRecipe.Param.*;

final class FilmControls extends LinearLayout {
    static final int INK = 0xff101112, WHITE = 0xfffafafa, DIM = 0xffbfc1c3, PANEL = 0xff242629;
    private static final FilmRecipe.Param[][] GROUPS = {
            {BRIGHTNESS, CONTRAST, HIGHLIGHTS, SHADOWS}, {SATURATION, WARMTH}, {GRAIN, VIGNETTE}};
    private final FilmActivity editor;
    private final LinearLayout tabs, sliders;
    private final ScrollView scroll;
    private final TextView undo, redo;
    private int group;

    FilmControls(FilmActivity editor) {
        super(editor);
        this.editor = editor;
        setOrientation(VERTICAL);
        setBackgroundColor(INK);
        tabs = row();
        addView(tabs, MATCH_PARENT, dp(40));
        for (String name : new String[]{getContext().getString(R.string.light), getContext().getString(R.string.color), getContext().getString(R.string.texture)}) {
            int index = tabs.getChildCount();
            tabs.addView(button(name, 14, v -> {
                group = index;
                render();
            }), weight());
        }
        undo = button("↶", 22, v -> { editor.history.undo(); editor.changed(); });
        undo.setContentDescription(getContext().getString(R.string.undo));
        redo = button("↷", 22, v -> { editor.history.redo(); editor.changed(); });
        redo.setContentDescription(getContext().getString(R.string.redo));
        tabs.addView(undo, weight());
        tabs.addView(redo, weight());
        tabs.addView(button(getContext().getString(R.string.reset), 11, v -> editor.select(editor.baseline())), dp(67), MATCH_PARENT);
        scroll = new ScrollView(editor);
        sliders = new LinearLayout(editor);
        sliders.setOrientation(VERTICAL);
        scroll.addView(sliders);
        addView(scroll, MATCH_PARENT, MATCH_PARENT);
    }

    void render() {
        undo.setEnabled(editor.history.canUndo());
        redo.setEnabled(editor.history.canRedo());
        undo.setAlpha(undo.isEnabled() ? 1 : .3f);
        redo.setAlpha(redo.isEnabled() ? 1 : .3f);
        for (int i = 0; i < GROUPS.length; i++) {
            TextView tab = (TextView) tabs.getChildAt(i);
            tab.setSelected(i == group);
            tab.setTextColor(tab.isSelected() ? AMBER : DIM);
            tab.setBackground(round(tab.isSelected() ? PANEL : INK, 9));
        }
        sliders.removeAllViews();
        scroll.scrollTo(0, 0);
        for (FilmRecipe.Param p : GROUPS[group]) slider(p);
    }

    private void slider(FilmRecipe.Param p) {
        LinearLayout line = row();
        sliders.addView(line, MATCH_PARENT, dp(42));
        TextView label = text(p.label, 12);
        label.setGravity(Gravity.CENTER_VERTICAL);
        label.setPadding(dp(10), 0, 0, 0);
        line.addView(label, dp(91), MATCH_PARENT);
        SeekBar bar = new SeekBar(editor);
        FilmRecipe start = editor.history.current();
        bar.setMax(p.max - p.min);
        bar.setProgress(start.get(p) - p.min);
        bar.setContentDescription(p.label);
        bar.setProgressTintList(ColorStateList.valueOf(AMBER));
        bar.setThumbTintList(ColorStateList.valueOf(WHITE));
        line.addView(bar, weight());
        TextView value = text(p.display(start.get(p)), 13);
        value.setTextColor(AMBER);
        line.addView(value, dp(38), MATCH_PARENT);
        TextView reset = button("↺", 18, v -> editor.select(start.with(p, editor.baseline().get(p))));
        reset.setContentDescription(getContext().getString(R.string.reset_param, p.label));
        reset.setTextColor(DIM);
        line.addView(reset, dp(40), MATCH_PARENT);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean tracking;
            public void onStartTrackingTouch(SeekBar b) { tracking = true; }
            public void onProgressChanged(SeekBar b, int level, boolean user) {
                if (!user) return;
                value.setText(p.display(level + p.min));
                FilmRecipe next = start.with(p, level + p.min);
                if (tracking) editor.preview(next);
                else editor.select(next);
            }
            public void onStopTrackingTouch(SeekBar b) {
                tracking = false;
                editor.select(start.with(p, b.getProgress() + p.min));
            }
        });
    }

    int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    LinearLayout row() {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER);
        return row;
    }

    static LayoutParams weight() { return new LayoutParams(0, MATCH_PARENT, 1); }

    GradientDrawable round(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    TextView text(String title, int size) {
        TextView v = new TextView(getContext());
        v.setText(title);
        v.setSingleLine();
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setTextColor(WHITE);
        v.setTextSize(size);
        v.setGravity(Gravity.CENTER);
        return v;
    }

    TextView button(String title, int size, View.OnClickListener click) {
        TextView v = text(title, size);
        v.setOnClickListener(click);
        v.setBackgroundResource(android.R.drawable.list_selector_background);
        return v;
    }
}
