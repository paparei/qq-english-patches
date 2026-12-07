package app.lostprc.extension;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** UI-thread state for one text component binding, never for an adapter position. */
public final class InlineTranslation implements View.OnAttachStateChangeListener {
    // The vertical BubbleLayoutCompatPress in both stock sender and receiver templates.
    private static final int BUBBLE_ID = 0x7f0a187f;
    private final long messageId;
    private View content;
    private LinearLayout host;
    private TextView label;
    private long request;

    private InlineTranslation(View content, long messageId) {
        this.messageId = messageId;
        if (!content.isAttachedToWindow() || !(content.getParent() instanceof LinearLayout)) return;
        LinearLayout parent = (LinearLayout) content.getParent();
        if (parent.getId() != BUBBLE_ID || parent.getOrientation() != LinearLayout.VERTICAL) return;
        this.content = content;
        host = parent;
        content.addOnAttachStateChangeListener(this);
    }

    public static InlineTranslation capture(InlineTranslation old, View view, long id) {
        // U1 can build both the full and selection menus for the same press.
        if (old != null && old.content == view && old.messageId == id && old.current()) return old;
        if (old != null) old.clear();
        return new InlineTranslation(view, id); // Non-null marker even for unsupported layouts: never fall through to QQ's translator.
    }

    public boolean current() {
        return content != null && content.isAttachedToWindow() && content.getParent() == host;
    }

    public void translate(String selected) {
        if (!current()) return;
        final long ticket = begin();
        OfflineEngine.translate(host.getContext().getApplicationContext(), selected,
                text -> finish(ticket, text), error -> finish(ticket, error));
    }

    long begin() {
        removeLabel(false);
        label = new TextView(host.getContext());
        label.setText("Translating… · Tap to dismiss");
        label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        label.setOnClickListener(v -> clear());
        host.addView(label, host.indexOfChild(content) + 1,
                new LinearLayout.LayoutParams(-2, -2));
        return ++request;
    }

    // OfflineEngine delivers both callbacks on the main looper. A new request, bind,
    // dismissal, scroll-out or detach makes an old ticket unusable (even for the same ID).
    void finish(long ticket, String message) {
        if (!current() || request != ticket || label == null || label.getParent() != host) return;
        label.setText(message + "\nTap to dismiss");
    }

    public void clear() { release(false); }

    private void release(boolean detaching) {
        ++request;
        if (content == null) return;
        content.removeOnAttachStateChangeListener(this);
        removeLabel(detaching);
        host = null;
        content = null;
    }

    private void removeLabel(boolean detaching) {
        if (label == null) return;
        TextView old = label;
        LinearLayout parent = host;
        label = null;
        old.setOnClickListener(null);
        if (old.getParent() != parent) return;
        if (detaching) {
            // Do not change the parent's child count during dispatchDetachedFromWindow.
            old.setVisibility(View.GONE);
            old.setText(null);
            new Handler(Looper.getMainLooper()).post(() -> { if (old.getParent() == parent) parent.removeView(old); });
        } else {
            parent.removeView(old);
        }
    }

    @Override public void onViewDetachedFromWindow(View v) { release(true); }
    @Override public void onViewAttachedToWindow(View v) { }
}
