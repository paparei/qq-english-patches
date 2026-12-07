package app.lostprc.extension;

import android.annotation.TargetApi;
import android.content.Context;
import android.icu.util.ULocale;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.OperationCanceledException;
import android.view.translation.*;

import java.util.Collections;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class OfflineEngine {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Executor WORK = Executors.newFixedThreadPool(2);

    private OfflineEngine() {}

    public static void translate(Context ctx, String text, Consumer<String> result, Consumer<String> error) {
        translate(ctx, text, new CancellationSignal(), result, error);
    }

    /** The caller may cancel its own request, e.g. when dismissing the translation UI. */
    public static void translate(Context ctx, String text, CancellationSignal cancel,
                                 Consumer<String> result, Consumer<String> error) {
        if (Build.VERSION.SDK_INT < 31) {
            MAIN.post(() -> error.accept("Offline translation requires Android 12 or newer."));
        } else if (text == null || text.isEmpty()) {
            MAIN.post(() -> error.accept("Select some Chinese text to translate."));
        } else {
            new Request(result, error).start(ctx.getApplicationContext(), text, cancel);
        }
    }

    @TargetApi(31)
    private static final class Request {
        private static final String CHECK_PROVIDER = "Check the device's translation provider and its offline Chinese-to-English model.";
        private final Consumer<String> result, error;
        private final CancellationSignal signal = new CancellationSignal();
        private final Runnable timeout = () -> finish(null, "Offline translation timed out. " + CHECK_PROVIDER);
        private CancellationSignal caller;
        private Translator translator;
        private volatile boolean done;

        Request(Consumer<String> result, Consumer<String> error) {
            this.result = result;
            this.error = error;
        }

        void start(Context ctx, String text, CancellationSignal cancel) {
            MAIN.post(() -> {
                caller = cancel;
                cancel.setOnCancelListener(() -> MAIN.post(() -> finish(null, "Offline translation canceled.")));
                MAIN.postDelayed(timeout, 15000);
                WORK.execute(() -> discover(ctx, text));
            });
        }

        void discover(Context ctx, String text) {
            if (done || signal.isCanceled()) return;
            try {
                TranslationManager manager = ctx.getSystemService(TranslationManager.class);
                if (manager == null) {
                    fail("No system translation provider is available. " + CHECK_PROVIDER);
                    return;
                }
                TranslationCapability best = null;
                int bestRank = -1;
                boolean downloading = false, downloadable = false;
                int format = TranslationSpec.DATA_FORMAT_TEXT;
                for (TranslationCapability cap : manager.getOnDeviceTranslationCapabilities(format, format)) {
                    TranslationSpec source = cap.getSourceSpec(), target = cap.getTargetSpec();
                    ULocale from = source.getLocale(), to = target.getLocale();
                    if (source.getDataFormat() != format || target.getDataFormat() != format
                            || !"zh".equals(from.getLanguage()) || !"en".equals(to.getLanguage())) continue;
                    downloading |= cap.getState() == TranslationCapability.STATE_DOWNLOADING;
                    downloadable |= cap.getState() == TranslationCapability.STATE_AVAILABLE_TO_DOWNLOAD;
                    if (cap.getState() != TranslationCapability.STATE_ON_DEVICE) continue;
                    // No script/region hint in the selection: prefer a generic source, then generic target.
                    int rank = (ULocale.CHINESE.equals(from) ? 2 : 0) + (ULocale.ENGLISH.equals(to) ? 1 : 0);
                    if (rank > bestRank) {
                        best = cap;
                        bestRank = rank;
                    }
                }
                if (best == null) {
                    fail(downloading ? "The Chinese-to-English model is downloading. Retry after it finishes."
                            : downloadable ? "Download the Chinese-to-English model in your device's translation provider, then retry."
                            : "No installed Chinese-to-English text model was reported. " + CHECK_PROVIDER);
                    return;
                }
                if (done) return;
                TranslationContext pair = new TranslationContext.Builder(best.getSourceSpec(), best.getTargetSpec()).build();
                manager.createOnDeviceTranslator(pair, MAIN::post, created -> onCreated(created, text));
            } catch (RuntimeException e) {
                fail("Could not open offline translation. " + CHECK_PROVIDER);
            }
        }

        // Creation, responses, cancellation and timeout are serialized on MAIN. Creation itself
        // cannot be canceled, so a translator delivered after the deadline still needs disposal.
        void onCreated(Translator created, String text) {
            if (done || caller.isCanceled()) {
                if (created != null) WORK.execute(created::destroy);
                return;
            }
            translator = created;
            if (created == null) {
                finish(null, "The provider could not start offline translation. " + CHECK_PROVIDER);
                return;
            }
            try {
                TranslationRequest request = new TranslationRequest.Builder()
                        .setFlags(TranslationRequest.FLAG_TRANSLATION_RESULT)
                        .setTranslationRequestValues(Collections.singletonList(TranslationRequestValue.forText(text))).build();
                created.translate(request, signal, MAIN::post, this::onResponse);
            } catch (OperationCanceledException e) {
                finish(null, "Offline translation canceled.");
            } catch (RuntimeException e) {
                finish(null, "The provider rejected this translation request. " + CHECK_PROVIDER);
            }
        }

        void onResponse(TranslationResponse response) {
            if (done || caller.isCanceled()) return;
            if (response.getTranslationStatus() == TranslationResponse.TRANSLATION_STATUS_SUCCESS) {
                if (!response.isFinalResponse()) return;
                TranslationResponseValue value = response.getTranslationResponseValues().get(0);
                if (value != null && value.getStatusCode() == TranslationResponseValue.STATUS_SUCCESS
                        && value.getText() != null && value.getText().length() != 0) {
                    finish(value.getText().toString(), null);
                    return;
                }
            }
            finish(null, "The provider returned no translation. Try a shorter selection. " + CHECK_PROVIDER);
        }

        void fail(String message) {
            MAIN.post(() -> finish(null, message));
        }

        void finish(String translated, String message) {
            if (done) return;
            done = true;
            MAIN.removeCallbacks(timeout);
            caller.setOnCancelListener(null);
            Translator owned = translator;
            translator = null;
            if (owned != null) WORK.execute(() -> {
                try {
                    if (message != null) signal.cancel();
                } finally {
                    owned.destroy();
                }
            });
            if (message == null) result.accept(translated); else error.accept(message);
        }
    }
}
