package app.lostprc.extension;

import android.net.Uri;

import junit.framework.TestCase;

public final class GoogleTranslateTest extends TestCase {
    public void testOnlySelectionIsEncodedAsOneQueryValue() {
        String text = " 你\n&tl=de+#%20/ ";
        Uri uri = GoogleTranslate.translationUri(text);
        assertEquals("https://translate.google.com/?sl=auto&tl=en&text="
                + "%20%E4%BD%A0%0A%26tl%3Dde%2B%23%2520%2F%20&op=translate", uri.toString());
        assertEquals(text, uri.getQueryParameter("text"));
        assertTrue(GoogleTranslate.isTranslatePage(uri));
    }

    public void testUnrelatedPagesCannotReplaceTranslator() {
        for (String url : new String[] {"http://translate.google.com/", "https://translate.google.com.evil.test/",
                "https://translate.google.com@evil.test/", "https://translate.google.com:8443/",
                "https://translate.google.com/elsewhere", "intent://translate.google.com/", "file:///"}) {
            assertFalse(url, GoogleTranslate.isTranslatePage(Uri.parse(url)));
        }
    }
}
