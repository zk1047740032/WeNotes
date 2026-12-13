package com.wenotes.app;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ScrollView;

import androidx.core.view.ViewCompat;

import java.time.Instant;

/** A bounded reading card that grows from, and returns to, its home-card bounds. */
final class ReadingCardDialog extends Dialog {
    private final View source;
    private final LibrarySnapshot library;
    private final int page;
    private final Rect origin = new Rect();
    private final Rect expanded = new Rect();
    private FrameLayout overlay;
    private ScrollView card;
    private ValueAnimator transition;
    private boolean closing;

    ReadingCardDialog(Context context, View source, LibrarySnapshot library, int page) {
        super(context);
        this.source = source;
        this.library = library;
        this.page = page;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        overlay = new FrameLayout(getContext());
        overlay.setOnClickListener(view -> cancel());
        card = new ScrollView(getContext());
        card.setBackgroundResource(R.drawable.card_background);
        card.setClipToOutline(true);
        card.setElevation(dp(8));
        card.setFillViewport(true);
        card.setVerticalScrollBarEnabled(true);
        ViewCompat.setAccessibilityPaneTitle(card, getContext().getString(page == 0
                ? R.string.reading_comparison_title : R.string.reading_timeline_expanded));
        card.addView(new ReadingCardContent(getContext(), page, library,
                Instant.now().getEpochSecond(), null, true));
        // Consume taps inside the card, including its empty state.
        card.setOnClickListener(view -> {});
        overlay.addView(card, new FrameLayout.LayoutParams(1, 1));
        setContentView(overlay);
        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.getDecorView().setPadding(0, 0, 0, 0);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0);
            window.setWindowAnimations(0);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        Window window = getWindow();
        if (window != null) window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT);
        overlay.post(() -> {
            if (!isShowing() || closing) return;
            int[] sourcePosition = new int[2];
            int[] overlayPosition = new int[2];
            source.getLocationOnScreen(sourcePosition);
            overlay.getLocationOnScreen(overlayPosition);
            origin.set(sourcePosition[0] - overlayPosition[0], sourcePosition[1] - overlayPosition[1],
                    sourcePosition[0] - overlayPosition[0] + source.getWidth(),
                    sourcePosition[1] - overlayPosition[1] + source.getHeight());
            int width = Math.min(source.getWidth() + dp(16), overlay.getWidth() - dp(32));
            int height = Math.round(overlay.getHeight() * 0.78f);
            if (page == 0) {
                View content = card.getChildAt(0);
                content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                height = Math.min(height, content.getMeasuredHeight());
            }
            int left = (overlay.getWidth() - width) / 2;
            int top = (overlay.getHeight() - height) / 2;
            expanded.set(left, top, left + width, top + height);
            FrostedBackdrop.apply(overlay, source.getRootView());
            source.setVisibility(View.INVISIBLE);
            animateBounds(origin, expanded, false);
        });
    }

    @Override public void dismiss() {
        if (closing) return;
        closing = true;
        if (card == null || expanded.isEmpty() || !ValueAnimator.areAnimatorsEnabled()) {
            dismissImmediately();
            return;
        }
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) card.getLayoutParams();
        Rect current = new Rect(params.leftMargin, params.topMargin,
                params.leftMargin + params.width, params.topMargin + params.height);
        animateBounds(current, origin, true);
    }

    void dismissImmediately() {
        closing = true;
        if (transition != null) transition.cancel();
        source.setVisibility(View.VISIBLE);
        super.dismiss();
        if (overlay != null) overlay.setBackground(null);
    }

    private void animateBounds(Rect from, Rect to, boolean dismissAfter) {
        if (transition != null) transition.cancel();
        if (!ValueAnimator.areAnimatorsEnabled()) {
            place(to);
            if (dismissAfter) dismissImmediately();
            return;
        }
        transition = ValueAnimator.ofFloat(0, 1);
        transition.setDuration(dismissAfter ? 180 : 260);
        transition.setInterpolator(new DecelerateInterpolator());
        transition.addUpdateListener(animation -> {
            float progress = (float) animation.getAnimatedValue();
            place(new Rect(blend(from.left, to.left, progress), blend(from.top, to.top, progress),
                    blend(from.right, to.right, progress), blend(from.bottom, to.bottom, progress)));
            if (dismissAfter && progress == 1) dismissImmediately();
        });
        place(from);
        transition.start();
    }

    private void place(Rect bounds) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(bounds.width(), bounds.height(),
                Gravity.TOP | Gravity.LEFT);
        params.leftMargin = bounds.left;
        params.topMargin = bounds.top;
        card.setLayoutParams(params);
    }

    private int blend(int from, int to, float progress) { return Math.round(from + (to - from) * progress); }
    private int dp(int value) { return Math.round(value * getContext().getResources().getDisplayMetrics().density); }
}
