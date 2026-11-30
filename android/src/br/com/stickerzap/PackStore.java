package br.com.stickerzap;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

/**
 * Pacotes de figurinhas guardados em disco. Java puro (sem classes Android) para poder
 * ser testado na JVM. Regras de validação iguais às do sample oficial do WhatsApp
 * (StickerPackValidator).
 */
public final class PackStore {
    public static final int MIN_STICKERS = 3;
    public static final int MAX_STICKERS = 30;
    public static final int MAX_CHARS = 128;
    public static final int MAX_EMOJIS = 3;
    public static final int STICKER_SIZE = 512;
    public static final int STICKER_MAX_BYTES = 100 * 1024;
    public static final int TRAY_MAX_BYTES = 50 * 1024;
    public static final int TRAY_MIN_DIM = 24;
    public static final int TRAY_MAX_DIM = 512;
    public static final String TRAY_FILE = "tray.png";
    /**
     * O WhatsApp recusa pacote com título ou autor vazio. Quando o usuário deixa em branco,
     * mandamos o "Hangul Filler" (U+3164), que aparece como espaço vazio.
     */
    public static final String BLANK = "\u3164";
    private static final String META_FILE = "pack.properties";

    public static final class Sticker {
        public final String file;
        public final List<String> emojis;

        Sticker(String file, List<String> emojis) {
            this.file = file;
            this.emojis = Collections.unmodifiableList(emojis);
        }
    }

    public static final class Pack {
        public final String id;
        public final String name;
        public final String publisher;
        public final int version;
        public final long created;
        public final boolean hasTray;
        public final List<Sticker> stickers;

        Pack(String id, String name, String publisher, int version, long created, boolean hasTray, List<Sticker> stickers) {
            this.id = id;
            this.name = name;
            this.publisher = publisher;
            this.version = version;
            this.created = created;
            this.hasTray = hasTray;
            this.stickers = Collections.unmodifiableList(stickers);
        }
    }

    private final File root;
    private final SecureRandom random = new SecureRandom();

    public PackStore(File root) {
        this.root = root;
        root.mkdirs();
    }

    // ---------- leitura ----------

    public synchronized List<Pack> list() {
        List<Pack> packs = new ArrayList<>();
        File[] dirs = root.listFiles(File::isDirectory);
        if (dirs != null) {
            for (File d : dirs) {
                Pack p = read(d.getName());
                if (p != null) packs.add(p);
            }
        }
        packs.sort((a, b) -> Long.compare(a.created, b.created));
        return packs;
    }

    public synchronized Pack get(String id) {
        return isValidId(id) ? read(id) : null;
    }

    /** Arquivo da capa ou de uma figurinha do pacote; null se não pertence a ele. */
    public synchronized File file(String id, String name) {
        Pack p = get(id);
        if (p == null || name == null) return null;
        boolean known = name.equals(TRAY_FILE) && p.hasTray;
        for (Sticker s : p.stickers) known |= s.file.equals(name);
        return known ? new File(dir(id), name) : null;
    }

    // ---------- escrita ----------

    public synchronized Pack create(String name, String publisher) throws IOException {
        checkText("Título", name);
        checkText("Autor", publisher);
        byte[] b = new byte[8];
        random.nextBytes(b);
        StringBuilder id = new StringBuilder("pack_");
        for (byte x : b) id.append(String.format("%02x", x));
        File d = dir(id.toString());
        if (!d.mkdirs()) throw new IOException("Não foi possível criar o pacote");
        Properties p = new Properties();
        p.setProperty("name", clean(name));
        p.setProperty("publisher", clean(publisher));
        p.setProperty("version", "1");
        p.setProperty("next", "1");
        p.setProperty("created", Long.toString(System.currentTimeMillis()));
        p.setProperty("stickers", "");
        save(id.toString(), p);
        return read(id.toString());
    }

    public synchronized Pack update(String id, String name, String publisher) throws IOException {
        checkText("Título", name);
        checkText("Autor", publisher);
        Properties p = load(id);
        p.setProperty("name", clean(name));
        p.setProperty("publisher", clean(publisher));
        bump(p);
        save(id, p);
        return read(id);
    }

    public synchronized void delete(String id) throws IOException {
        if (load(id) == null) return;
        File d = dir(id);
        File[] files = d.listFiles();
        if (files != null) for (File f : files) delete(f);
        delete(d);
    }

    public synchronized String addSticker(String id, byte[] webp, List<String> emojis) throws IOException {
        Properties p = load(id);
        List<String> files = stickerFiles(p);
        if (files.size() >= MAX_STICKERS) throw new IOException("O pacote já tem " + MAX_STICKERS + " figurinhas (máximo do WhatsApp)");
        checkSticker(webp);
        List<String> em = cleanEmojis(emojis);
        int n = Integer.parseInt(p.getProperty("next", "1"));
        String file = "s" + n + ".webp";
        writeFile(new File(dir(id), file), webp);
        files.add(file);
        p.setProperty("next", Integer.toString(n + 1));
        p.setProperty("stickers", join(files));
        p.setProperty("emoji." + file, join(em));
        bump(p);
        save(id, p);
        return file;
    }

    public synchronized void deleteSticker(String id, String file) throws IOException {
        Properties p = load(id);
        List<String> files = stickerFiles(p);
        if (!files.remove(file)) return;
        p.setProperty("stickers", join(files));
        p.remove("emoji." + file);
        bump(p);
        save(id, p);
        delete(new File(dir(id), file));
    }

    public synchronized void setTray(String id, byte[] png) throws IOException {
        Properties p = load(id);
        int[] wh = pngSize(png);
        if (wh == null) throw new IOException("A capa precisa ser PNG");
        if (png.length > TRAY_MAX_BYTES) throw new IOException("Capa acima de 50 KB");
        if (wh[0] < TRAY_MIN_DIM || wh[0] > TRAY_MAX_DIM || wh[1] < TRAY_MIN_DIM || wh[1] > TRAY_MAX_DIM)
            throw new IOException("Capa com tamanho inválido: " + wh[0] + "×" + wh[1]);
        writeFile(new File(dir(id), TRAY_FILE), png);
        bump(p);
        save(id, p);
    }

    // ---------- validação ----------

    /** Problemas que impedem enviar o pacote ao WhatsApp (lista vazia = pronto). */
    public synchronized List<String> problems(String id) {
        List<String> out = new ArrayList<>();
        Pack p = get(id);
        if (p == null) {
            out.add("Pacote não encontrado");
            return out;
        }
        if (p.stickers.size() < MIN_STICKERS)
            out.add("Faltam " + (MIN_STICKERS - p.stickers.size()) + " figurinha(s): o WhatsApp exige no mínimo " + MIN_STICKERS);
        if (p.stickers.size() > MAX_STICKERS) out.add("Máximo de " + MAX_STICKERS + " figurinhas");
        if (!p.hasTray) out.add("Pacote sem capa");
        try {
            checkText("Título", p.name);
            checkText("Autor", p.publisher);
        } catch (IOException e) {
            out.add(e.getMessage());
        }
        for (Sticker s : p.stickers) {
            try {
                checkSticker(readBytes(new File(dir(id), s.file)));
                if (s.emojis.isEmpty() || s.emojis.size() > MAX_EMOJIS) out.add(s.file + ": precisa de 1 a 3 emojis");
            } catch (IOException e) {
                out.add(s.file + ": " + e.getMessage());
            }
        }
        return out;
    }

    // Título e autor são opcionais (vazio vira BLANK para o WhatsApp); só há limite de tamanho.
    static void checkText(String label, String v) throws IOException {
        if (clean(v).length() > MAX_CHARS) throw new IOException(label + " passa de " + MAX_CHARS + " caracteres");
    }

    static String clean(String v) {
        return v == null ? "" : v.trim();
    }

    /** Texto que vai para o WhatsApp: o digitado ou, se vazio, o caractere invisível. */
    public static String forWhatsApp(String v) {
        return clean(v).isEmpty() ? BLANK : clean(v);
    }

    static void checkSticker(byte[] webp) throws IOException {
        if (webp.length > STICKER_MAX_BYTES) throw new IOException("Figurinha acima de 100 KB (" + webp.length / 1024 + " KB)");
        int[] wh = webpSize(webp);
        if (wh == null) throw new IOException("O arquivo não é um WebP válido");
        if (wh[0] != STICKER_SIZE || wh[1] != STICKER_SIZE) throw new IOException("A figurinha precisa ter 512×512 (recebido: " + wh[0] + "×" + wh[1] + ")");
        if (webpAnimated(webp)) throw new IOException("Figurinhas animadas não são suportadas");
    }

    static List<String> cleanEmojis(List<String> emojis) throws IOException {
        List<String> out = new ArrayList<>();
        if (emojis != null) for (String e : emojis) {
            String t = e == null ? "" : e.trim();
            if (!t.isEmpty() && !t.contains(",")) out.add(t);
        }
        if (out.isEmpty()) throw new IOException("Escolha pelo menos 1 emoji");
        if (out.size() > MAX_EMOJIS) throw new IOException("No máximo " + MAX_EMOJIS + " emojis");
        return out;
    }

    /** {largura, altura} lidos do cabeçalho RIFF/WEBP, ou null. */
    static int[] webpSize(byte[] b) {
        if (b.length < 30 || !tag(b, 0, "RIFF") || !tag(b, 8, "WEBP")) return null;
        if (tag(b, 12, "VP8X")) return new int[]{u24(b, 24) + 1, u24(b, 27) + 1};
        if (tag(b, 12, "VP8 ")) {
            // quadro-chave: 3 bytes de tag + assinatura 9d 01 2a + largura/altura 14 bits
            if ((b[23] & 0xff) != 0x9d || (b[24] & 0xff) != 0x01 || (b[25] & 0xff) != 0x2a) return null;
            return new int[]{u16(b, 26) & 0x3fff, u16(b, 28) & 0x3fff};
        }
        if (tag(b, 12, "VP8L")) {
            if ((b[20] & 0xff) != 0x2f) return null;
            int bits = (b[21] & 0xff) | (b[22] & 0xff) << 8 | (b[23] & 0xff) << 16 | (b[24] & 0xff) << 24;
            return new int[]{(bits & 0x3fff) + 1, ((bits >> 14) & 0x3fff) + 1};
        }
        return null;
    }

    static boolean webpAnimated(byte[] b) {
        return b.length >= 21 && tag(b, 12, "VP8X") && (b[20] & 0x02) != 0;
    }

    static int[] pngSize(byte[] b) {
        byte[] sig = {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a};
        if (b.length < 24 || !Arrays.equals(Arrays.copyOf(b, 8), sig) || !tag(b, 12, "IHDR")) return null;
        return new int[]{be32(b, 16), be32(b, 20)};
    }

    static boolean isValidId(String id) {
        return id != null && id.matches("pack_[0-9a-f]{16}");
    }

    // ---------- internos ----------

    private File dir(String id) {
        return new File(root, id);
    }

    private Pack read(String id) {
        try {
            Properties p = load(id);
            if (p == null) return null;
            List<Sticker> stickers = new ArrayList<>();
            for (String f : stickerFiles(p)) {
                String em = p.getProperty("emoji." + f, "");
                stickers.add(new Sticker(f, em.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(em.split(",")))));
            }
            return new Pack(id, p.getProperty("name", ""), p.getProperty("publisher", ""),
                    Integer.parseInt(p.getProperty("version", "1")),
                    Long.parseLong(p.getProperty("created", "0")),
                    new File(dir(id), TRAY_FILE).isFile(), stickers);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private Properties load(String id) throws IOException {
        if (!isValidId(id)) throw new IOException("Pacote inválido");
        File f = new File(dir(id), META_FILE);
        if (!f.isFile()) throw new IOException("Pacote não encontrado");
        Properties p = new Properties();
        try (Reader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            p.load(r);
        }
        return p;
    }

    private void save(String id, Properties p) throws IOException {
        File f = new File(dir(id), META_FILE);
        File tmp = new File(dir(id), META_FILE + ".tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            p.store(w, null);
        }
        if (!tmp.renameTo(f)) {
            delete(f);
            if (!tmp.renameTo(f)) throw new IOException("Falha ao salvar o pacote");
        }
    }

    private static List<String> stickerFiles(Properties p) {
        String s = p.getProperty("stickers", "");
        return s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split(",")));
    }

    // WhatsApp só recarrega o pacote quando image_data_version muda.
    private static void bump(Properties p) {
        p.setProperty("version", Integer.toString(Integer.parseInt(p.getProperty("version", "1")) + 1));
    }

    // java.nio.file.Files e String.join só existem a partir do Android 8; o app suporta o 7.
    static String join(List<String> items) {
        StringBuilder b = new StringBuilder();
        for (String s : items) {
            if (b.length() > 0) b.append(',');
            b.append(s);
        }
        return b.toString();
    }

    private static void delete(File f) throws IOException {
        if (f.exists() && !f.delete()) throw new IOException("Não foi possível apagar " + f.getName());
    }

    private static byte[] readBytes(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static void writeFile(File f, byte[] data) throws IOException {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(data);
        }
    }

    private static boolean tag(byte[] b, int o, String t) {
        for (int i = 0; i < 4; i++) if (b[o + i] != (byte) t.charAt(i)) return false;
        return true;
    }

    private static int u16(byte[] b, int o) {
        return (b[o] & 0xff) | (b[o + 1] & 0xff) << 8;
    }

    private static int u24(byte[] b, int o) {
        return (b[o] & 0xff) | (b[o + 1] & 0xff) << 8 | (b[o + 2] & 0xff) << 16;
    }

    private static int be32(byte[] b, int o) {
        return (b[o] & 0xff) << 24 | (b[o + 1] & 0xff) << 16 | (b[o + 2] & 0xff) << 8 | (b[o + 3] & 0xff);
    }
}
