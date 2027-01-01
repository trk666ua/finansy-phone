package app.finansy.phone;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Записи в закрытой папке приложения: data.json и по одной автокопии в день. */
final class Store {
    static final Charset UTF8 = Charset.forName("UTF-8");
    static final int KEEP = 60;
    private final File dir, data, copies;

    Store(File root) {
        dir = new File(root, "finansy");
        data = new File(dir, "data.json");
        copies = new File(dir, "backups");
    }

    synchronized String load() throws IOException {
        return data.exists() ? read(data) : null;
    }

    /** day — местная дата ГГГГ-ММ-ДД. Перед первым за день изменением сохраняется прошлая версия. */
    synchronized void save(String text, String day) throws IOException {
        if (text == null || !text.startsWith("{") || !text.endsWith("}")) throw new IOException("повреждённые данные");
        if (!copies.isDirectory() && !copies.mkdirs()) throw new IOException("нет места или доступа");
        File copy = new File(copies, "data-" + day + ".json");
        if (data.exists() && !copy.exists()) {
            write(copy, read(data));
            List<String> all = list();
            for (int i = KEEP; i < all.size(); i++) new File(copies, "data-" + all.get(i) + ".json").delete();
        }
        write(data, text);
    }

    /** Даты автокопий, новые первыми. */
    synchronized List<String> list() {
        List<String> r = new ArrayList<String>();
        String[] names = copies.list();
        if (names != null) {
            Arrays.sort(names);
            for (int i = names.length - 1; i >= 0; i--)
                if (names[i].matches("data-\\d{4}-\\d\\d-\\d\\d\\.json")) r.add(names[i].substring(5, 15));
        }
        return r;
    }

    synchronized String copy(String day) throws IOException {
        if (day == null || !day.matches("\\d{4}-\\d\\d-\\d\\d")) throw new IOException("неверная дата");
        return read(new File(copies, "data-" + day + ".json"));
    }

    /** Ключ доступа к GitHub и отметки обмена. Закрытая папка приложения, другим программам не видна. */
    synchronized String syncGet() throws IOException {
        File f = new File(dir, "sync.json");
        return f.exists() ? read(f) : null;
    }

    synchronized void syncSet(String text) throws IOException {
        File f = new File(dir, "sync.json");
        if (text == null) {
            if (f.exists() && !f.delete()) throw new IOException("не удалось удалить ключ");
            return;
        }
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("нет места или доступа");
        write(f, text);
    }

    /** Записи перед тем, как обмен что-то заменит или удалит. */
    synchronized void keepBefore() throws IOException {
        if (data.exists()) write(new File(dir, "before-sync.json"), read(data));
    }

    synchronized String before() throws IOException {
        File f = new File(dir, "before-sync.json");
        return f.exists() ? read(f) : null;
    }

    synchronized void keepBroken(String stamp) throws IOException {
        if (data.exists()) write(new File(dir, "broken-" + stamp + ".json"), read(data));
    }

    /** Сначала пишем рядом, потом подменяем: при сбое старый файл остаётся целым. */
    private static void write(File to, String text) throws IOException {
        File tmp = new File(to.getPath() + ".tmp");
        FileOutputStream out = new FileOutputStream(tmp);
        try {
            out.write(text.getBytes(UTF8));
            out.flush();
            out.getFD().sync();
        } finally {
            out.close();
        }
        if (!tmp.renameTo(to)) throw new IOException("не удалось записать файл");
    }

    private static String read(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            return readAll(in, 64 << 20);
        } finally {
            in.close();
        }
    }

    static String readAll(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) > 0; ) {
            out.write(b, 0, n);
            if (out.size() > max) throw new IOException("файл слишком большой");
        }
        return new String(out.toByteArray(), UTF8);
    }
}
