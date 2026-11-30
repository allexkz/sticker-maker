package br.com.stickerzap;

import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.util.Base64;
import android.webkit.JavascriptInterface;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.List;

/** Exposto ao JS como window.StickerBridge. Todo método devolve JSON {ok, ...} ou {ok:false, error}. */
public class StickerBridge {
    static final String WHATSAPP = "com.whatsapp";
    static final String WHATSAPP_BUSINESS = "com.whatsapp.w4b";

    private final MainActivity activity;
    private final PackStore store;

    StickerBridge(MainActivity activity) {
        this.activity = activity;
        this.store = StickerProvider.store(activity);
    }

    interface Action {
        Object run() throws Exception;
    }

    private static String result(Action a) {
        try {
            JSONObject o = new JSONObject();
            o.put("ok", true);
            o.put("data", a.run());
            return o.toString();
        } catch (Exception e) {
            return error(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    static String error(String msg) {
        try {
            return new JSONObject().put("ok", false).put("error", msg).toString();
        } catch (JSONException e) {
            return "{\"ok\":false}";
        }
    }

    private JSONObject toJson(PackStore.Pack p) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", p.id);
        o.put("name", p.name);
        o.put("publisher", p.publisher);
        o.put("version", p.version);
        o.put("hasTray", p.hasTray);
        JSONArray st = new JSONArray();
        for (PackStore.Sticker s : p.stickers) {
            st.put(new JSONObject().put("file", s.file).put("emojis", new JSONArray(s.emojis)));
        }
        o.put("stickers", st);
        o.put("problems", new JSONArray(store.problems(p.id)));
        return o;
    }

    private static byte[] decode(String b64) {
        return Base64.decode(b64, Base64.DEFAULT);
    }

    private static List<String> emojis(String csv) {
        return Arrays.asList(csv == null ? new String[0] : csv.split(","));
    }

    @JavascriptInterface
    public String listPacks() {
        return result(() -> {
            JSONArray a = new JSONArray();
            for (PackStore.Pack p : store.list()) a.put(toJson(p));
            return a;
        });
    }

    @JavascriptInterface
    public String getPack(String id) {
        return result(() -> {
            PackStore.Pack p = store.get(id);
            if (p == null) throw new Exception("Pacote não encontrado");
            return toJson(p);
        });
    }

    @JavascriptInterface
    public String createPack(String name, String publisher) {
        return result(() -> toJson(store.create(name, publisher)));
    }

    @JavascriptInterface
    public String updatePack(String id, String name, String publisher) {
        return result(() -> toJson(store.update(id, name, publisher)));
    }

    @JavascriptInterface
    public String deletePack(String id) {
        return result(() -> {
            store.delete(id);
            return true;
        });
    }

    @JavascriptInterface
    public String addSticker(String id, String webpBase64, String emojiCsv) {
        return result(() -> store.addSticker(id, decode(webpBase64), emojis(emojiCsv)));
    }

    @JavascriptInterface
    public String deleteSticker(String id, String file) {
        return result(() -> {
            store.deleteSticker(id, file);
            return true;
        });
    }

    @JavascriptInterface
    public String setTray(String id, String pngBase64) {
        return result(() -> {
            store.setTray(id, decode(pngBase64));
            return true;
        });
    }

    /** Qual WhatsApp está instalado ("com.whatsapp", "com.whatsapp.w4b") ou null. */
    String installedWhatsApp() {
        for (String pkg : new String[]{WHATSAPP, WHATSAPP_BUSINESS}) {
            try {
                activity.getPackageManager().getPackageInfo(pkg, 0);
                return pkg;
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        return null;
    }

    /** Pergunta ao WhatsApp se o pacote já foi adicionado (mesma consulta do sample oficial). */
    @JavascriptInterface
    public String isInWhatsApp(String id) {
        return result(() -> {
            String pkg = installedWhatsApp();
            if (pkg == null) return false;
            Uri uri = new Uri.Builder().scheme("content").authority(pkg + ".provider.sticker_whitelist_check")
                    .appendPath("is_whitelisted")
                    .appendQueryParameter("authority", StickerProvider.AUTHORITY)
                    .appendQueryParameter("identifier", id).build();
            try (Cursor c = activity.getContentResolver().query(uri, null, null, null, null)) {
                return c != null && c.moveToFirst() && c.getInt(c.getColumnIndexOrThrow("result")) == 1;
            } catch (Exception e) {
                return false;
            }
        });
    }

    /** Abre a confirmação do WhatsApp. O resultado chega em window.__onWhatsAppResult. */
    @JavascriptInterface
    public String addToWhatsApp(String id) {
        return result(() -> {
            PackStore.Pack p = store.get(id);
            if (p == null) throw new Exception("Pacote não encontrado");
            List<String> problems = store.problems(id);
            if (!problems.isEmpty()) throw new Exception(problems.get(0));
            String pkg = installedWhatsApp();
            if (pkg == null) throw new Exception("WhatsApp não está instalado neste celular");
            activity.runOnUiThread(() -> activity.launchAddPack(p.id, PackStore.forWhatsApp(p.name), pkg));
            return true;
        });
    }
}
