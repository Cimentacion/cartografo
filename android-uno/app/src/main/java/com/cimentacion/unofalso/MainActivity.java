package com.cimentacion.unofalso;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

// UNO FALSO. La app lleva el juego dentro (assets/index.html) y, cada vez que se abre,
// se baja la última versión de uno/index.html del repo. Si ha cambiado, la guarda para la próxima vez
// (no recarga en caliente: el juego pesa 6 MB y cortaría una partida recién empezada).
public class MainActivity extends Activity {
    private static final String JUEGO_URL = "https://raw.githubusercontent.com/Cimentacion/cartografo/uno-falso/uno/index.html";
    private static final String BASE = "https://unofalso.app.local/";
    private static final int PEDIR_MICRO = 7;
    private WebView web;
    private PermissionRequest pendiente;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Puente(), "AndroidApp");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (u.toString().startsWith(BASE)) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) { }
                return true;
            }
            @Override
            public void onPageFinished(WebView v, String url) {
                // dentro de la app ya se está a pantalla completa: sobra el botón
                v.evaluateJavascript("(function(){var b=document.getElementById('btnFs');if(b)b.style.display='none';})()", null);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            // el micro solo se usa para grabar la frase del botón ¡UNO!
            @Override
            public void onPermissionRequest(final PermissionRequest req) {
                runOnUiThread(() -> {
                    boolean audio = false;
                    for (String r : req.getResources()) if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) audio = true;
                    if (!audio) { req.deny(); return; }
                    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        req.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                    } else {
                        pendiente = req;
                        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, PEDIR_MICRO);
                    }
                });
            }
        });
        setContentView(web);
        pantallaCompleta();

        final String actual = leerLocal();
        web.loadDataWithBaseURL(BASE, actual, "text/html", "UTF-8", null);
        new Thread(() -> {
            String nuevo = descargar();
            if (nuevo == null || !nuevo.contains("</html>") || nuevo.length() == actual.length() && nuevo.equals(actual)) return;
            guardar(nuevo);
        }).start();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code != PEDIR_MICRO || pendiente == null) return;
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) pendiente.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
        else pendiente.deny();
        pendiente = null;
    }

    private File copia() { return new File(getFilesDir(), "index.html"); }

    // La copia descargada manda, salvo que el APK instalado sea más nuevo que ella.
    private String leerLocal() {
        try {
            File f = copia();
            long apk = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
            if (f.exists() && f.lastModified() > apk) return leer(new FileInputStream(f));
        } catch (Exception e) { }
        try { return leer(getAssets().open("index.html")); } catch (Exception e) { return "<html><body style='background:#000;color:#fff'>No se pudo cargar el juego.</body></html>"; }
    }

    private String leer(InputStream in) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
        in.close();
        return new String(o.toByteArray(), StandardCharsets.UTF_8);
    }

    private String descargar() {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(JUEGO_URL + "?t=" + System.currentTimeMillis()).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(20000);
            c.setUseCaches(false);
            if (c.getResponseCode() != 200) return null;
            return leer(c.getInputStream());
        } catch (Exception e) { return null; }
    }

    private void guardar(String html) {
        try {
            File tmp = new File(getFilesDir(), "index.tmp");
            FileOutputStream o = new FileOutputStream(tmp);
            o.write(html.getBytes(StandardCharsets.UTF_8));
            o.close();
            tmp.renameTo(copia());
        } catch (Exception e) { }
    }

    private void pantallaCompleta() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (f) pantallaCompleta();
    }

    @Override
    public void onBackPressed() { moveTaskToBack(true); }

    @Override protected void onPause() { super.onPause(); web.onPause(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); }
    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }

    public class Puente {
        @JavascriptInterface public boolean app() { return true; }
    }
}
