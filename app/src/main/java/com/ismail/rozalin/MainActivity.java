package com.ismail.rozalin;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.AlarmClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Locale;

public class MainActivity extends Activity {

    /* غيّر هذا الرابط لو رابط موقعك مختلف */
    static final String SITE_URL = "https://rozalin.vercel.app";

    private WebView web;
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private boolean pendingListen = false;
    private boolean triedFallbackLang = false;
    private String recLang = "ar-SD";
    private String siteHost;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setStatusBarColor(0xFF1A1F3A);
        getWindow().setNavigationBarColor(0xFF1A1F3A);

        siteHost = Uri.parse(SITE_URL).getHost();

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int r = tts.setLanguage(new Locale("ar"));
                ttsReady = (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED);
            }
        });

        web = new WebView(this);
        web.setBackgroundColor(0xFF0F1220);
        setContentView(web, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setUserAgentString(s.getUserAgentString() + " RozalinApp");

        web.addJavascriptInterface(new Bridge(), "Android");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                String scheme = u.getScheme();
                if (("https".equals(scheme) || "http".equals(scheme)) && siteHost != null && siteHost.equals(u.getHost())) {
                    return false;
                }
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, u);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception e) {
                    // لا يوجد تطبيق يفتح هذا الرابط
                }
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsAlert(WebView view, String url, String message, final JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton("حسناً", (d, w) -> result.confirm())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message, final JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton("نعم", (d, w) -> result.confirm())
                        .setNegativeButton("لا", (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, final JsPromptResult result) {
                final EditText input = new EditText(MainActivity.this);
                if (defaultValue != null) input.setText(defaultValue);
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setView(input)
                        .setPositiveButton("موافق", (d, w) -> result.confirm(input.getText().toString()))
                        .setNegativeButton("إلغاء", (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }
        });

        web.loadUrl(SITE_URL);
    }

    /* تشغيل كود جافاسكريبت داخل الصفحة */
    private void js(final String code) {
        web.post(() -> web.evaluateJavascript(code, null));
    }

    /* ---------------- الإدخال الصوتي ---------------- */
    private void beginListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingListen = true;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            js("window.onNativeSpeechError && window.onNativeSpeechError('unavailable')");
            return;
        }
        if (recognizer != null) {
            recognizer.destroy();
            recognizer = null;
        }
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {
                js("window.onNativeListening && window.onNativeListening(true)");
            }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {
                js("window.onNativeListening && window.onNativeListening(false)");
            }
            @Override public void onError(int error) {
                js("window.onNativeListening && window.onNativeListening(false)");
                if ((error == 12 || error == 13) && !triedFallbackLang) {
                    triedFallbackLang = true;
                    recLang = "ar-SA";
                    beginListening();
                    return;
                }
                js("window.onNativeSpeechError && window.onNativeSpeechError('" + error + "')");
            }
            @Override public void onResults(Bundle results) {
                js("window.onNativeListening && window.onNativeListening(false)");
                ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (list != null && !list.isEmpty()) {
                    js("window.onNativeSpeech && window.onNativeSpeech(" + JSONObject.quote(list.get(0)) + ")");
                } else {
                    js("window.onNativeSpeechError && window.onNativeSpeechError('7')");
                }
            }
            @Override public void onPartialResults(Bundle partialResults) {}
            @Override public void onEvent(int eventType, Bundle params) {}
        });

        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, recLang);
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
        recognizer.startListening(intent);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1) {
            boolean ok = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (ok && pendingListen) {
                pendingListen = false;
                beginListening();
            } else {
                pendingListen = false;
                js("window.onNativeSpeechError && window.onNativeSpeechError('no_permission')");
            }
        }
    }

    /* ---------------- الجسر بين الصفحة والتطبيق ---------------- */
    public class Bridge {

        @JavascriptInterface
        public boolean isNative() {
            return true;
        }

        /* إضافة منبه حقيقي في تطبيق الساعة */
        @JavascriptInterface
        public boolean setAlarm(int hour, int minute, String message, boolean daily) {
            try {
                Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
                i.putExtra(AlarmClock.EXTRA_HOUR, hour);
                i.putExtra(AlarmClock.EXTRA_MINUTES, minute);
                i.putExtra(AlarmClock.EXTRA_MESSAGE, (message == null || message.isEmpty()) ? "روزالين" : message);
                i.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                i.putExtra(AlarmClock.EXTRA_VIBRATE, true);
                if (daily) {
                    ArrayList<Integer> days = new ArrayList<>();
                    days.add(Calendar.SUNDAY);
                    days.add(Calendar.MONDAY);
                    days.add(Calendar.TUESDAY);
                    days.add(Calendar.WEDNESDAY);
                    days.add(Calendar.THURSDAY);
                    days.add(Calendar.FRIDAY);
                    days.add(Calendar.SATURDAY);
                    i.putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, days);
                }
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        /* فتح رابط أو تطبيق (واتساب، يوتيوب، اتصال...) */
        @JavascriptInterface
        public boolean openLink(String url) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public void startListening() {
            runOnUiThread(() -> {
                triedFallbackLang = false;
                recLang = "ar-SD";
                beginListening();
            });
        }

        @JavascriptInterface
        public void stopListening() {
            runOnUiThread(() -> {
                if (recognizer != null) recognizer.stopListening();
            });
        }

        @JavascriptInterface
        public boolean hasArabicTts() {
            return ttsReady;
        }

        @JavascriptInterface
        public void speak(final String text, final float pitch) {
            runOnUiThread(() -> {
                if (!ttsReady || text == null) return;
                String t = text.length() > 3500 ? text.substring(0, 3500) : text;
                tts.setPitch(pitch);
                tts.setSpeechRate(0.95f);
                tts.speak(t, TextToSpeech.QUEUE_FLUSH, null, "rz" + System.nanoTime());
            });
        }

        @JavascriptInterface
        public void stopSpeak() {
            runOnUiThread(() -> {
                if (tts != null) tts.stop();
            });
        }
    }

    @Override
    protected void onDestroy() {
        if (recognizer != null) recognizer.destroy();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
