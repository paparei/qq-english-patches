package app.lostprc.extension;

import android.os.Build;
import android.os.Looper;

import junit.framework.TestCase;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

public final class OfflineEngineTest extends TestCase {
    public void testEmptySelectionGetsActionableMainThreadErrorWithoutProvider() throws Exception {
        ArrayBlockingQueue<String> replies = new ArrayBlockingQueue<>(1);
        OfflineEngine.translate(null, "", text -> replies.add("unexpected success"),
                message -> replies.add(Looper.myLooper() == Looper.getMainLooper() ? message : "wrong thread"));
        String message = replies.poll(3, TimeUnit.SECONDS);
        assertNotNull(message);
        assertTrue(message, message.contains(Build.VERSION.SDK_INT < 31 ? "Android 12" : "Select"));
    }
}
