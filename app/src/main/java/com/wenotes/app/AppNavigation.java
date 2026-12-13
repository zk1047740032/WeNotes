package com.wenotes.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

final class AppNavigation {
    static void bind(Activity activity, int selected) {
        applyWindowInsets(activity);
        int[] items = {R.id.nav_home, R.id.nav_shelf, R.id.nav_connection};
        int indicatorSpace = activity.getResources().getDimensionPixelSize(R.dimen.nav_indicator_space);
        for (int i = 0; i < items.length; i++) {
            final int destination = i;
            View item = activity.findViewById(items[i]);
            item.setSelected(i == selected);
            item.setPadding(0, 0, 0, i == selected ? indicatorSpace : 0);
            item.setOnClickListener(view -> {
                if (destination == 1 && activity instanceof BookshelfActivity) {
                    ((BookshelfActivity) activity).openRecent();
                    return;
                }
                if (destination == 0 && activity instanceof MainActivity
                        || destination == 2 && activity instanceof ConnectionActivity) return;
                Class<?> target = destination == 0 ? MainActivity.class : destination == 2
                        ? ConnectionActivity.class : BookshelfActivity.class;
                Intent intent = new Intent(activity, target)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                activity.startActivity(intent);
            });
        }
    }

    private static void applyWindowInsets(Activity activity) {
        View navigation = activity.findViewById(R.id.bottom_navigation);
        ViewGroup root = (ViewGroup) navigation.getParent();
        // Let the capsule shadow fade into the system gesture area.
        root.setClipToPadding(false);
        navigation.setClipToOutline(true);
        if (Build.VERSION.SDK_INT >= 28) {
            navigation.setOutlineSpotShadowColor(activity.getColor(R.color.nav_shadow));
        }
        if (Build.VERSION.SDK_INT >= 27 && Build.VERSION.SDK_INT < 35) {
            activity.getWindow().setNavigationBarColor(activity.getColor(R.color.background));
        }
        WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
        root.setFitsSystemWindows(false);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets safeArea = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            Insets keyboard = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(safeArea.left, safeArea.top, safeArea.right,
                    Math.max(safeArea.bottom, keyboard.bottom));
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(root);
    }
}
