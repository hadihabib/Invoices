package com.hadi.invoices;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.*;
import android.widget.Toast;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.UUID;

public class MainActivity extends Activity {
    private static final String HOME = "file:///android_asset/index.html";
    private static final int PICK_JSON = 101;
    private WebView web;
    private ValueCallback<Uri[]> picker;
    private final Downloads downloads = new Downloads();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setBlockNetworkLoads(true);
        s.setSupportMultipleWindows(false);
        web.addJavascriptInterface(downloads, "AndroidFiles");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return !HOME.equals(r.getUrl().toString()); }
            @Override public boolean shouldOverrideUrlLoading(WebView v, String url) { return !HOME.equals(url); }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (picker != null) picker.onReceiveValue(null);
                picker = cb;
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try { startActivityForResult(i, PICK_JSON); }
                catch (Exception e) { picker.onReceiveValue(null); picker = null; toast("تعذر فتح مدير الملفات"); }
                return true;
            }
        });
        web.loadUrl(HOME);
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_JSON && picker != null) {
            Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
            picker.onReceiveValue(uri == null ? null : new Uri[]{uri});
            picker = null;
        }
    }
    private void toast(String s) { runOnUiThread(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show()); }
    @Override protected void onDestroy() {
        if (picker != null) { picker.onReceiveValue(null); picker = null; }
        downloads.clear();
        if (web != null) { web.removeJavascriptInterface("AndroidFiles"); web.destroy(); }
        super.onDestroy();
    }
    private static class Pending {
        Uri uri; OutputStream out; long expected, written;
        Pending(Uri u, OutputStream o, long n) { uri=u; out=o; expected=n; }
    }
    private class Downloads {
        private final HashMap<String,Pending> jobs = new HashMap<>();
        @JavascriptInterface public synchronized String begin(String filename, String mime, long size) {
            if (size < 1 || size > 250L * 1024 * 1024 || jobs.size() >= 3) return "";
            if (!"application/pdf".equals(mime) && !"application/json".equals(mime)) return "";
            if (filename == null || filename.isEmpty() || filename.length() > 200 || filename.contains("/") || filename.contains("\\")) return "";
            if (!filename.endsWith("application/pdf".equals(mime)?".pdf":".json")) return "";
            Uri uri=null;
            try {
                ContentValues cv=new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, filename);
                cv.put(MediaStore.MediaColumns.MIME_TYPE,mime);
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/Invoices");
                cv.put(MediaStore.MediaColumns.IS_PENDING,1);
                uri=getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,cv);
                if (uri==null) return "";
                OutputStream out=getContentResolver().openOutputStream(uri,"w");
                if(out==null) throw new IllegalStateException();
                String id=UUID.randomUUID().toString();
                jobs.put(id,new Pending(uri,out,size)); return id;
            } catch(Exception e) { if(uri!=null) delete(uri); return ""; }
        }
        @JavascriptInterface public synchronized boolean append(String id,String b64) {
            Pending p=jobs.get(id);
            if(p==null || b64==null || b64.length()>200000) return false;
            try {
                byte[] bytes=Base64.decode(b64,Base64.DEFAULT);
                if(p.written+bytes.length>p.expected) throw new IllegalStateException();
                p.out.write(bytes); p.written+=bytes.length; return true;
            } catch(Exception e) { abort(id); return false; }
        }
        @JavascriptInterface public synchronized boolean finish(String id) {
            Pending p=jobs.remove(id); if(p==null) return false;
            try {
                p.out.close(); if(p.expected!=p.written) throw new IllegalStateException();
                ContentValues cv=new ContentValues(); cv.put(MediaStore.MediaColumns.IS_PENDING,0);
                if(getContentResolver().update(p.uri,cv,null,null)<1) throw new IllegalStateException();
                toast("تم الحفظ في Downloads/Invoices"); return true;
            } catch(Exception e) { delete(p.uri); return false; }
        }
        @JavascriptInterface public synchronized void abort(String id) {
            Pending p=jobs.remove(id); if(p==null)return;
            try { p.out.close(); } catch(Exception ignored) {} delete(p.uri);
        }
        synchronized void clear(){ for(String id:jobs.keySet().toArray(new String[0])) abort(id); }
        private void delete(Uri u){try{getContentResolver().delete(u,null,null);}catch(Exception ignored){}}
    }
}
