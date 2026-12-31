package com.soracis.fiveatatime;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Bottom/second-screen companion: queue progress at a glance.
 *  Purely decorative — the top screen is fully functional alone.
 *  Untested on Thor hardware until Steven tries it. */
final class StatsPresentation extends Presentation {
    private TextView body;

    StatsPresentation(Context context, Display display) {
        super(context, display);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } catch (Exception ignored) {}

        LinearLayout root = new LinearLayout(getContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.rgb(10, 10, 18));
        int pad = (int) (24 * getContext().getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(getContext());
        title.setText("FIVE AT A TIME");
        title.setTextColor(Color.rgb(255, 190, 0));
        title.setTextSize(26);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        root.addView(title);

        body = new TextView(getContext());
        body.setTextColor(Color.rgb(235, 235, 245));
        body.setTextSize(19);
        body.setGravity(Gravity.CENTER);
        body.setLineSpacing(0, 1.35f);
        root.addView(body);

        setContentView(root);
    }

    void update(String text) {
        if (body != null) body.setText(text);
    }
}
