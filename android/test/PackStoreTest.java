package br.com.stickerzap;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Testes do PackStore na JVM: java PackStoreTest <webp-512-alpha> <png-96> <webp-512-lossy> <webp-512-lossless> */
public class PackStoreTest {
    static int failures = 0;

    static void ok(boolean cond, String msg) {
        System.out.println((cond ? "PASS  " : "FAIL  ") + msg);
        if (!cond) failures++;
    }

    interface Body {
        void run() throws Exception;
    }

    static void throwsIO(String msg, Body b) {
        try {
            b.run();
            ok(false, msg + " (não lançou)");
        } catch (IOException e) {
            ok(true, msg + " → \"" + e.getMessage() + "\"");
        } catch (Exception e) {
            ok(false, msg + " (lançou " + e + ")");
        }
    }

    // WebP mínimo só com cabeçalho VP8X (suficiente para a leitura de dimensões)
    static byte[] fakeVp8x(int w, int h, boolean animated) {
        byte[] b = new byte[30];
        System.arraycopy("RIFF".getBytes(), 0, b, 0, 4);
        System.arraycopy("WEBPVP8X".getBytes(), 0, b, 8, 8);
        b[16] = 10;
        b[20] = (byte) (animated ? 0x02 : 0x10);
        int ww = w - 1, hh = h - 1;
        b[24] = (byte) ww; b[25] = (byte) (ww >> 8); b[26] = (byte) (ww >> 16);
        b[27] = (byte) hh; b[28] = (byte) (hh >> 8); b[29] = (byte) (hh >> 16);
        return b;
    }

    public static void main(String[] args) throws Exception {
        byte[] webp = Files.readAllBytes(new File(args[0]).toPath());
        byte[] png96 = Files.readAllBytes(new File(args[1]).toPath());
        byte[] lossyNoAlpha = Files.readAllBytes(new File(args[2]).toPath());
        byte[] lossless = Files.readAllBytes(new File(args[3]).toPath());
        File root = Files.createTempDirectory("packstore").toFile();
        PackStore st = new PackStore(root);
        List<String> smile = Collections.singletonList("😀");

        // leitura de dimensões nos três formatos de WebP
        ok(Arrays.equals(PackStore.webpSize(webp), new int[]{512, 512}), "webpSize VP8X 512×512");
        ok(Arrays.equals(PackStore.webpSize(lossyNoAlpha), new int[]{512, 512}), "webpSize VP8 simples 512×512: " + Arrays.toString(PackStore.webpSize(lossyNoAlpha)));
        ok(Arrays.equals(PackStore.webpSize(lossless), new int[]{512, 512}), "webpSize VP8L 512×512: " + Arrays.toString(PackStore.webpSize(lossless)));
        ok(Arrays.equals(PackStore.pngSize(png96), new int[]{96, 96}), "pngSize 96×96");
        ok(PackStore.webpSize("nada".getBytes()) == null, "webpSize rejeita lixo");

        PackStore.Pack p = st.create("Pacote ção 🎉", "Autor Ñ");
        ok(p.name.equals("Pacote ção 🎉") && p.publisher.equals("Autor Ñ"), "cria com acentos e emoji");
        ok(PackStore.isValidId(p.id) && p.id.matches("[\\w-.,'\\s]+"), "id válido para o WhatsApp: " + p.id);
        ok(st.problems(p.id).size() >= 2, "pacote vazio tem problemas: " + st.problems(p.id));

        throwsIO("rejeita figurinha 256×256", () -> st.addSticker(p.id, fakeVp8x(256, 256, false), smile));
        throwsIO("rejeita figurinha animada", () -> st.addSticker(p.id, fakeVp8x(512, 512, true), smile));
        ByteArrayOutputStream big = new ByteArrayOutputStream();
        big.write(webp);
        big.write(new byte[101 * 1024]);
        throwsIO("rejeita > 100 KB", () -> st.addSticker(p.id, big.toByteArray(), smile));
        throwsIO("rejeita sem emoji", () -> st.addSticker(p.id, webp, Arrays.asList("", " ")));
        throwsIO("rejeita 4 emojis", () -> st.addSticker(p.id, webp, Arrays.asList("😀", "😁", "😂", "🤣")));
        PackStore.Pack blank = st.create("  ", "");
        ok(blank.name.isEmpty() && blank.publisher.isEmpty(), "aceita título e autor vazios");
        ok(PackStore.forWhatsApp(blank.name).equals("ㅤ") && PackStore.forWhatsApp(" x ").equals("x"), "vazio vai como U+3164 para o WhatsApp");
        for (int i = 0; i < 3; i++) st.addSticker(blank.id, webp, smile);
        st.setTray(blank.id, png96);
        ok(st.problems(blank.id).isEmpty(), "pacote sem título/autor fica pronto: " + st.problems(blank.id));
        st.delete(blank.id);
        char[] longName = new char[129];
        Arrays.fill(longName, 'a');
        throwsIO("rejeita título > 128", () -> st.update(p.id, new String(longName), "x"));
        throwsIO("rejeita capa que não é PNG", () -> st.setTray(p.id, webp));
        throwsIO("rejeita id malicioso", () -> st.addSticker("../x", webp, smile));

        int v0 = st.get(p.id).version;
        String f1 = st.addSticker(p.id, webp, Arrays.asList("😀", "🎉"));
        st.addSticker(p.id, lossyNoAlpha, smile);
        ok(st.problems(p.id).stream().anyMatch(s -> s.startsWith("Faltam 1")), "com 2: falta 1 → " + st.problems(p.id));
        st.addSticker(p.id, lossless, smile);
        ok(st.problems(p.id).contains("Pacote sem capa"), "sem capa ainda");
        st.setTray(p.id, png96);
        ok(st.problems(p.id).isEmpty(), "3 figurinhas + capa = pronto: " + st.problems(p.id));
        PackStore.Pack p2 = st.get(p.id);
        ok(p2.version > v0, "image_data_version sobe (" + v0 + " → " + p2.version + ")");
        ok(p2.stickers.get(0).emojis.equals(Arrays.asList("😀", "🎉")), "emojis guardados");
        ok(st.file(p.id, f1) != null && st.file(p.id, "tray.png") != null, "file() acha figurinha e capa");
        ok(st.file(p.id, "pack.properties") == null && st.file(p.id, "../x") == null, "file() não expõe outros arquivos");

        int v1 = p2.version;
        st.update(p.id, "Novo nome", "Outro autor");
        ok(st.get(p.id).name.equals("Novo nome") && st.get(p.id).version > v1, "renomear sobe versão");

        st.deleteSticker(p.id, f1);
        ok(st.get(p.id).stickers.size() == 2 && !new File(root, p.id + "/" + f1).exists(), "apaga figurinha e arquivo");
        ok(!st.problems(p.id).isEmpty(), "com 2 volta a ter problema");

        // persistência: nova instância lê o mesmo disco
        PackStore st2 = new PackStore(root);
        ok(st2.get(p.id).name.equals("Novo nome") && st2.get(p.id).stickers.size() == 2, "relê do disco");
        String f4 = st.addSticker(p.id, webp, smile);
        ok(!f4.equals(f1), "nome de arquivo não é reaproveitado (" + f4 + ")");

        for (int i = st.get(p.id).stickers.size(); i < 30; i++) st.addSticker(p.id, webp, smile);
        throwsIO("rejeita a 31ª", () -> st.addSticker(p.id, webp, smile));

        PackStore.Pack q = st.create("B", "B");
        ok(st.list().size() == 2 && st.list().get(0).id.equals(p.id), "lista em ordem de criação");
        st.delete(q.id);
        ok(st.list().size() == 1 && !new File(root, q.id).exists(), "apaga pacote");

        System.out.println(failures == 0 ? "\nPackStore: TUDO OK" : "\nPackStore: " + failures + " FALHA(S)");
        System.exit(failures == 0 ? 0 : 1);
    }
}
