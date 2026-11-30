package br.com.stickerzap;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.UriMatcher;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/**
 * Entrega os pacotes ao WhatsApp. Mesma interface do StickerContentProvider do sample oficial
 * (github.com/WhatsApp/stickers), mas lendo os arquivos do armazenamento interno.
 */
public class StickerProvider extends ContentProvider {
    public static final String AUTHORITY = "br.com.stickerzap.stickercontentprovider";

    private static final int METADATA = 1, METADATA_ONE = 2, STICKERS = 3, ASSET = 4;
    private static final UriMatcher MATCHER = new UriMatcher(UriMatcher.NO_MATCH);

    static {
        MATCHER.addURI(AUTHORITY, "metadata", METADATA);
        MATCHER.addURI(AUTHORITY, "metadata/*", METADATA_ONE);
        MATCHER.addURI(AUTHORITY, "stickers/*", STICKERS);
        MATCHER.addURI(AUTHORITY, "stickers_asset/*/*", ASSET);
    }

    private static PackStore store;

    static synchronized PackStore store(Context c) {
        if (store == null) store = new PackStore(new File(c.getApplicationContext().getFilesDir(), "packs"));
        return store;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    private PackStore store() {
        return store(getContext());
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        switch (MATCHER.match(uri)) {
            case METADATA: {
                MatrixCursor c = metadataCursor();
                for (PackStore.Pack p : store().list()) addMetadata(c, p);
                return c;
            }
            case METADATA_ONE: {
                MatrixCursor c = metadataCursor();
                PackStore.Pack p = store().get(uri.getLastPathSegment());
                if (p != null) addMetadata(c, p);
                return c;
            }
            case STICKERS: {
                MatrixCursor c = new MatrixCursor(new String[]{"sticker_file_name", "sticker_emoji", "sticker_accessibility_text"});
                PackStore.Pack p = store().get(uri.getLastPathSegment());
                if (p != null && ready(p)) {
                    for (PackStore.Sticker s : p.stickers) c.addRow(new Object[]{s.file, PackStore.join(s.emojis), null});
                }
                return c;
            }
            default:
                throw new IllegalArgumentException("URI desconhecida: " + uri);
        }
    }

    private static MatrixCursor metadataCursor() {
        return new MatrixCursor(new String[]{
                "sticker_pack_identifier", "sticker_pack_name", "sticker_pack_publisher", "sticker_pack_icon",
                "android_play_store_link", "ios_app_download_link", "sticker_pack_publisher_email",
                "sticker_pack_publisher_website", "sticker_pack_privacy_policy_website",
                "sticker_pack_license_agreement_website", "image_data_version",
                "whatsapp_will_not_cache_stickers", "animated_sticker_pack"});
    }

    // Só expõe pacotes completos: o WhatsApp rejeita os que não passam na validação.
    private boolean ready(PackStore.Pack p) {
        return store().problems(p.id).isEmpty();
    }

    private void addMetadata(MatrixCursor c, PackStore.Pack p) {
        if (!ready(p)) return;
        c.addRow(new Object[]{p.id, PackStore.forWhatsApp(p.name), PackStore.forWhatsApp(p.publisher), PackStore.TRAY_FILE, "", "", "", "", "", "",
                Integer.toString(p.version), 0, 0});
    }

    @Override
    public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
        if (MATCHER.match(uri) != ASSET) return null;
        List<String> seg = uri.getPathSegments();
        if (seg.size() != 3) throw new IllegalArgumentException("URI inválida: " + uri);
        File f = store().file(seg.get(1), seg.get(2));
        if (f == null || !f.isFile()) throw new FileNotFoundException(uri.toString());
        ParcelFileDescriptor pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        return new AssetFileDescriptor(pfd, 0, f.length());
    }

    @Override
    public String getType(Uri uri) {
        switch (MATCHER.match(uri)) {
            case METADATA:
                return "vnd.android.cursor.dir/vnd." + AUTHORITY + ".metadata";
            case METADATA_ONE:
                return "vnd.android.cursor.item/vnd." + AUTHORITY + ".metadata";
            case STICKERS:
                return "vnd.android.cursor.dir/vnd." + AUTHORITY + ".stickers";
            case ASSET:
                return PackStore.TRAY_FILE.equals(uri.getLastPathSegment()) ? "image/png" : "image/webp";
            default:
                throw new IllegalArgumentException("URI desconhecida: " + uri);
        }
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
