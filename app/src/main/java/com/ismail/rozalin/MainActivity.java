package com.ismail.rozalin;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.AlarmClock;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.telephony.SmsManager;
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

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    /* غيّر هذا الرابط لو رابط موقعك مختلف */
    static final String SITE_URL = "https://rozalin.vercel.app";

    private WebView web;
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private volatile boolean customVoice = false;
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

            @Override
            public void onPageFinished(WebView view, String url) {
                String host = Uri.parse(url).getHost();
                if (siteHost != null && siteHost.equals(host)) {
                    view.evaluateJavascript(
                        "(function(){if(window.__rzPhone)return;window.__rzPhone=1;"
                        + "var s=document.createElement('script');s.src='/phone.js';"
                        + "document.body.appendChild(s);})()", null);
                }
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

    private void js(final String code) {
        web.post(() -> web.evaluateJavascript(code, null));
    }

    private boolean has(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void ask(final String... permissions) {
        runOnUiThread(() -> requestPermissions(permissions, 2));
    }

    private static String norm(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT)
                .replaceAll("[\\u064B-\\u065F\\u0670\\u0640]", "")
                .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
                .replace('ة', 'ه').replace('ى', 'ي')
                .trim();
    }

    private String lookupName(String number) {
        if (number == null) return "";
        if (!has(Manifest.permission.READ_CONTACTS) || number.isEmpty()) return number;
        Uri uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
        try (Cursor c = getContentResolver().query(uri,
                new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception e) {
            return number;
        }
        return number;
    }

    private List<Voice> arabicVoices() {
        List<Voice> out = new ArrayList<>();
        try {
            if (tts == null || tts.getVoices() == null) return out;
            List<String> names = new ArrayList<>();
            for (Voice v : tts.getVoices()) {
                String lang = v.getLocale().getLanguage();
                if (!lang.startsWith("ar")) continue;
                if (v.getFeatures() != null && v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
                names.add(v.getName());
            }
            Collections.sort(names);
            for (String n : names) {
                for (Voice v : tts.getVoices()) {
                    if (v.getName().equals(n)) {
                        out.add(v);
                        break;
                    }
                }
            }
        } catch (Exception e) {
            return out;
        }
        return out;
    }

    /* ---------------- الإدخال الصوتي ---------------- */
    private void beginListening() {
        if (!has(Manifest.permission.RECORD_AUDIO)) {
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
                    for (int d = Calendar.SUNDAY; d <= Calendar.SATURDAY; d++) days.add(d);
                    i.putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, days);
                }
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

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
        public boolean openPackage(String pkg) {
            try {
                Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
                if (i == null) return false;
                startActivity(i);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean openByLabel(String name) {
            try {
                String want = norm(name);
                if (want.length() < 2) return false;
                Intent main = new Intent(Intent.ACTION_MAIN);
                main.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> apps = getPackageManager().queryIntentActivities(main, 0);
                String exact = null;
                String partial = null;
                for (ResolveInfo info : apps) {
                    String label = norm(String.valueOf(info.loadLabel(getPackageManager())));
                    if (label.equals(want)) {
                        exact = info.activityInfo.packageName;
                        break;
                    }
                    if (partial == null && want.length() >= 3 && label.contains(want)) {
                        partial = info.activityInfo.packageName;
                    }
                }
                String pkg = exact != null ? exact : partial;
                return pkg != null && openPackage(pkg);
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public void requestPhonePermissions() {
            ask(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE,
                    Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS);
        }

        @JavascriptInterface
        public String findContacts(String query) {
            if (!has(Manifest.permission.READ_CONTACTS)) {
                ask(Manifest.permission.READ_CONTACTS);
                return "{\"error\":\"permission\"}";
            }
            try {
                String want = norm(query);
                JSONArray exact = new JSONArray();
                JSONArray partial = new JSONArray();
                HashSet<String> seen = new HashSet<>();
                try (Cursor c = getContentResolver().query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                                ContactsContract.CommonDataKinds.Phone.NUMBER},
                        null, null, null)) {
                    while (c != null && c.moveToNext()) {
                        String name = c.getString(0);
                        String number = c.getString(1);
                        if (name == null || number == null || want.isEmpty()) continue;
                        String n = norm(name);
                        if (!n.contains(want)) continue;
                        String key = number.replaceAll("[^0-9]", "");
                        if (key.length() > 9) key = key.substring(key.length() - 9);
                        if (!seen.add(key)) continue;
                        JSONObject o = new JSONObject();
                        o.put("name", name);
                        o.put("number", number);
                        if (n.equals(want)) exact.put(o);
                        else if (partial.length() < 8) partial.put(o);
                    }
                }
                JSONObject out = new JSONObject();
                out.put("items", exact.length() > 0 ? exact : partial);
                return out.toString();
            } catch (Exception e) {
                return "{\"error\":\"failed\"}";
            }
        }

        @JavascriptInterface
        public String call(String number) {
            if (!has(Manifest.permission.CALL_PHONE)) {
                ask(Manifest.permission.CALL_PHONE);
                return "permission";
            }
            try {
                Intent i = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(number)));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return "ok";
            } catch (Exception e) {
                return "error";
            }
        }

        @JavascriptInterface
        public String sendSms(String number, String text) {
            if (!has(Manifest.permission.SEND_SMS)) {
                ask(Manifest.permission.SEND_SMS);
                return "permission";
            }
            try {
                SmsManager sm = Build.VERSION.SDK_INT >= 31
                        ? getSystemService(SmsManager.class)
                        : SmsManager.getDefault();
                sm.sendMultipartTextMessage(number, null, sm.divideMessage(text), null, null);
                return "ok";
            } catch (Exception e) {
                return "error";
            }
        }

        @JavascriptInterface
        public String readSms(int limit, boolean askPermission) {
            if (!has(Manifest.permission.READ_SMS)) {
                if (askPermission) ask(Manifest.permission.READ_SMS);
                return "{\"error\":\"permission\"}";
            }
            try {
                JSONArray items = new JSONArray();
                try (Cursor c = getContentResolver().query(
                        Telephony.Sms.Inbox.CONTENT_URI,
                        new String[]{"address", "body", "date"},
                        null, null, "date DESC")) {
                    while (c != null && items.length() < limit && c.moveToNext()) {
                        String from = c.getString(0);
                        JSONObject o = new JSONObject();
                        o.put("from", from == null ? "" : from);
                        o.put("name", lookupName(from));
                        o.put("body", c.getString(1));
                        o.put("date", c.getLong(2));
                        items.put(o);
                    }
                }
                JSONObject out = new JSONObject();
                out.put("items", items);
                return out.toString();
            } catch (Exception e) {
                return "{\"error\":\"failed\"}";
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
        public String listVoices() {
            try {
                JSONArray out = new JSONArray();
                for (Voice v : arabicVoices()) {
                    JSONObject o = new JSONObject();
                    o.put("name", v.getName());
                    o.put("country", v.getLocale().getCountry());
                    o.put("network", v.isNetworkConnectionRequired());
                    out.put(o);
                }
                return out.toString();
            } catch (Exception e) {
                return "[]";
            }
        }

        @JavascriptInterface
        public void setVoice(final String name) {
            runOnUiThread(() -> {
                if (!ttsReady) return;
                if (name != null && !name.isEmpty()) {
                    for (Voice v : arabicVoices()) {
                        if (v.getName().equals(name)) {
                            tts.setVoice(v);
                            customVoice = true;
                            return;
                        }
                    }
                }
                tts.setLanguage(new Locale("ar"));
                customVoice = false;
            });
        }

        @JavascriptInterface
        public void speak(final String text, final float pitch) {
            runOnUiThread(() -> {
                if (!ttsReady || text == null) return;
                String t = text.length() > 3500 ? text.substring(0, 3500) : text;
                tts.setPitch(customVoice ? 1.0f : pitch);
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
