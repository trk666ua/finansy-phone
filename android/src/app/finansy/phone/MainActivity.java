package app.finansy.phone;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Окно с той же программой, что на телефоне и ноутбуке (assets/index.html).
 * Записи хранит Store в закрытой папке приложения. В сеть выходят только
 * fetchRates() и, если включена синхронизация, github() — за зашифрованным файлом.
 */
public class MainActivity extends Activity {
    private static final String BASE = "https://finansy.invalid/";
    private static final String NBU = "https://bank.gov.ua/NBUStatService/v1/statdirectory/exchange?json";
    /** Только эти адреса: имя владельца, закрытый репозиторий и один зашифрованный файл в нём. */
    private static final String GH_PATHS = "/user|/repos/[A-Za-z0-9_.-]+/finansy-dannye(/contents/zapisi\\.fin|/git/blobs/[0-9a-f]{40,64})?";
    static String api = "https://api.github.com";
    private static final int PICK = 1, EXPORT = 2;

    private WebView web;
    private Store store;
    private ValueCallback<Uri[]> pick;
    private int exportId = -1;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(getFilesDir());
        web = new WebView(this);
        web.setBackgroundColor(getResources().getColor(getResources().getIdentifier("bg", "color", getPackageName())));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setBlockNetworkLoads(true);            // сама страница в интернет не ходит
        web.addJavascriptInterface(new Bridge(), "FinAndroid");
        web.setWebViewClient(new WebViewClient() {
            // без @Override: метод появился в API 24, а собираем с библиотекой API 23; на телефоне он переопределяется как обычно
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();              // ссылки на магазины и НБУ — в браузер, только по нажатию
                if (r.hasGesture() && ("https".equals(u.getScheme()) || "http".equals(u.getScheme()))) open(u);
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (pick != null) pick.onReceiveValue(null);
                pick = cb;
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                try {
                    startActivityForResult(i, PICK);
                } catch (ActivityNotFoundException e) {
                    pick = null;
                    return false;
                }
                return true;
            }
        });
        setContentView(web);
        try {
            InputStream in = getAssets().open("index.html");
            try {
                web.loadDataWithBaseURL(BASE, Store.readAll(in, 16 << 20), "text/html", "utf-8", null);
            } finally {
                in.close();
            }
        } catch (IOException e) {
            web.loadData("Error: " + e.getMessage(), "text/plain", "utf-8");
        }
    }

    private void open(Uri u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (ActivityNotFoundException ignored) {
            // нет браузера — остаёмся в приложении
        }
    }

    /** «Назад» закрывает открытое окно, потом ведёт на главную и только затем сворачивает приложение. */
    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.finBack ? finBack() : false", new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String v) {
                if (!"true".equals(v)) moveTaskToBack(true);
            }
        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent i) {
        Uri u = result == RESULT_OK && i != null ? i.getData() : null;
        if (request == PICK && pick != null) {
            pick.onReceiveValue(u == null ? null : new Uri[]{u});
            pick = null;
        } else if (request == EXPORT) {
            writeExport(exportId, u);
            exportId = -1;
        } else {
            super.onActivityResult(request, result, i);
        }
    }

    /** Текст копии ждёт на диске: пока открыты «Файлы», Android может выгрузить приложение из памяти. */
    private File exportFile() {
        return new File(getCacheDir(), "export.tmp");
    }

    private void writeExport(final int id, final Uri u) {
        if (u == null) {
            exportFile().delete();
            reply(id, json("ok", JSONObject.NULL));
            return;
        }
        new Thread() {
            @Override
            public void run() {
                try {
                    InputStream in = new FileInputStream(exportFile());
                    String text;
                    try {
                        text = Store.readAll(in, 64 << 20);
                    } finally {
                        in.close();
                    }
                    OutputStream out = getContentResolver().openOutputStream(u, "wt");
                    if (out == null) throw new IOException("файл недоступен");
                    try {
                        out.write(text.getBytes(Store.UTF8));
                    } finally {
                        out.close();
                    }
                    done(id, json("ok", "файл записан"), "Сохранено: файл записан");
                } catch (Exception e) {
                    done(id, json("err", why(e)), "Не сохранилось: " + why(e));
                }
                exportFile().delete();
            }
        }.start();
    }

    /** Если приложение успели выгрузить, страница ответа уже не ждёт — показываем его сами. */
    private void done(int id, String answer, final String words) {
        if (id >= 0) {
            reply(id, answer);
            return;
        }
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(MainActivity.this, words, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void fetchRates(final int id) {
        new Thread() {
            @Override
            public void run() {
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) new URL(NBU).openConnection();
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(15000);
                    if (c.getResponseCode() != 200) throw new IOException("ответ " + c.getResponseCode());
                    InputStream in = c.getInputStream();
                    try {
                        reply(id, json("text", Store.readAll(in, 2 << 20)));
                    } finally {
                        in.close();
                    }
                } catch (Exception e) {
                    reply(id, json("err", "сайт НБУ не отвечает, проверьте интернет"));
                } finally {
                    if (c != null) c.disconnect();
                }
            }
        }.start();
    }

    private void github(final int id, JSONObject m) throws JSONException, IOException {
        final String method = m.getString("method"), path = m.getString("path"), token = m.getString("token");
        final String body = m.isNull("body") ? null : m.getString("body");
        if (!(method.equals("GET") || method.equals("PUT")) || !path.matches(GH_PATHS)) throw new IOException("адрес не разрешён");
        new Thread() {
            @Override
            public void run() {
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) new URL(api + path).openConnection();
                    c.setInstanceFollowRedirects(false);   // ключ не должен уйти на другой адрес
                    c.setUseCaches(false);
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(25000);
                    c.setRequestMethod(method);
                    c.setRequestProperty("Authorization", "Bearer " + token);
                    c.setRequestProperty("Accept", "application/vnd.github+json");
                    c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
                    c.setRequestProperty("User-Agent", "finansy");
                    if (body != null) {
                        byte[] b = body.getBytes(Store.UTF8);
                        c.setDoOutput(true);
                        c.setRequestProperty("Content-Type", "application/json");
                        OutputStream out = c.getOutputStream();
                        try {
                            out.write(b);
                        } finally {
                            out.close();
                        }
                    }
                    int s = c.getResponseCode();
                    InputStream in = s >= 400 ? c.getErrorStream() : c.getInputStream();
                    String t = "";
                    if (in != null) {
                        try {
                            t = Store.readAll(in, 100 << 20);
                        } finally {
                            in.close();
                        }
                    }
                    reply(id, new JSONObject().put("s", s).put("t", t).toString());
                } catch (Exception e) {
                    reply(id, json("err", "Нет связи с GitHub. Проверьте интернет и разрешение «Сеть» у приложения"));
                } finally {
                    if (c != null) c.disconnect();
                }
            }
        }.start();
    }

    private void reply(final int id, final String s) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                web.evaluateJavascript("finReply(" + id + "," + JSONObject.quote(s) + ")", null);
            }
        });
    }

    /** Цвет полос системы вслед за темой, выбранной в приложении. */
    private void bars(final boolean dark) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                int bg = Color.parseColor(dark ? "#121817" : "#ffffff");
                web.setBackgroundColor(bg);
                getWindow().setStatusBarColor(bg);
                getWindow().setNavigationBarColor(bg);
                View d = getWindow().getDecorView();
                int light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | 0x10;   // 0x10 — светлая нижняя полоса, API 26
                int f = d.getSystemUiVisibility();
                d.setSystemUiVisibility(dark ? f & ~light : f | light);
            }
        });
    }

    private static String json(String k, Object v) {
        try {
            return new JSONObject().put(k, v).toString();
        } catch (JSONException e) {
            return "{\"err\":\"ошибка ответа\"}";
        }
    }

    private static String why(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static String now(String format) {
        return new SimpleDateFormat(format, Locale.US).format(new Date());
    }

    /** Просьбы страницы. Пустая строка в ответ — результат придёт позже через finReply. */
    private final class Bridge {
        @JavascriptInterface
        public String call(final int id, String message) {
            try {
                final JSONObject m = new JSONObject(message);
                String op = m.getString("op");
                if (op.equals("load")) {
                    String t = store.load();
                    return new JSONObject().put("data", t == null ? JSONObject.NULL : t).put("path", "").toString();
                } else if (op.equals("save")) {
                    store.save(m.getString("data"), now("yyyy-MM-dd"));
                } else if (op.equals("broken")) {
                    store.keepBroken(now("yyyyMMdd-HHmmss"));
                } else if (op.equals("backups")) {
                    return new JSONObject().put("list", new JSONArray(store.list())).toString();
                } else if (op.equals("backup")) {
                    return json("text", store.copy(m.getString("day")));
                } else if (op.equals("bars")) {
                    bars(m.getBoolean("dark"));
                } else if (op.equals("copy")) {
                    final String text = m.getString("text");
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Список", text));
                        }
                    });
                } else if (op.equals("syncget")) {
                    String t = store.syncGet();
                    return json("data", t == null ? JSONObject.NULL : t);
                } else if (op.equals("syncset")) {
                    store.syncSet(m.isNull("data") ? null : m.getString("data"));
                } else if (op.equals("before")) {
                    store.keepBefore();
                } else if (op.equals("beforeget")) {
                    String t = store.before();
                    return json("text", t == null ? JSONObject.NULL : t);
                } else if (op.equals("gh")) {
                    github(id, m);
                    return "";
                } else if (op.equals("nbu")) {
                    fetchRates(id);
                    return "";
                } else if (op.equals("export")) {
                    final String name = m.getString("name");
                    FileOutputStream tmp = new FileOutputStream(exportFile());
                    try {
                        tmp.write(m.getString("text").getBytes(Store.UTF8));
                    } finally {
                        tmp.close();
                    }
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            exportId = id;
                            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                                    .setType(name.endsWith(".csv") ? "text/csv" : "application/json").putExtra(Intent.EXTRA_TITLE, name);
                            try {
                                startActivityForResult(i, EXPORT);
                            } catch (ActivityNotFoundException e) {
                                reply(id, json("err", "на телефоне нет приложения «Файлы»"));
                            }
                        }
                    });
                    return "";
                } else {
                    return json("err", "неизвестная команда");
                }
                return json("ok", true);
            } catch (Exception e) {
                return json("err", why(e));
            }
        }
    }
}
