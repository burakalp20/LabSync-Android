import com.google.zxing.BinaryBitmap;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import kotlin.Unit;
import lab.*;
import lab.mobile.Api;

class OfflineCheck {
    // QR görselinden seçilen kodu kesip döndürerek okuyucuyu farklı yönlerde sınar.
    static String readFrame(BufferedImage sheet, int index, int turns) throws Exception {
        int width = 360;
        byte[] pixels = new byte[width * width];
        for (int y = 0; y < width; y++) {
            for (int x = 0; x < width; x++) {
                int dx = x, dy = y;
                for (int step = 0; step < turns; step++) {
                    int previousX = dx;
                    dx = width - 1 - dy;
                    dy = previousX;
                }
                int rgb = sheet.getRGB(20 + index % 2 * 400 + x, index / 2 * 420 + y);
                pixels[dy * width + dx] = (byte) (rgb & 255);
            }
        }
        var frame = new PlanarYUVLuminanceSource(pixels, width, width, 0, 0, width, width, false);
        return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(frame))).getText();
    }

    // Geçerli kodların okunmasını ve hatalı kontrol hanesinin reddedilmesini denetler.
    static void checkFrames() throws Exception {
        var image = ImageIO.read(Path.of("demo/qr-kodlari.png").toFile());
        var codes = List.of("EKP-E1-18", "EKP-E2-19", "EKP-E3-20", "EKP-E2-91");
        for (int i = 0; i < codes.size(); i++) {
            for (int turns = 0; turns < 4; turns++) {
                String raw = readFrame(image, i, turns);
                if (!raw.equals(codes.get(i))) throw new AssertionError(raw);
                try {
                    String id = CoreKt.equipmentFromQr(raw);
                    if (i == 3 || !id.equals("E" + (i + 1))) throw new AssertionError(id);
                } catch (Rule e) {
                    if (i != 3 || !e.getCode().equals("QR_GECERSIZ")) throw e;
                }
            }
        }
        System.out.println("QR frames: 16/16 OK");
    }

    // Önce T2 gönderse de saatler eşit olduğu için T1 kaydının öncelik kazanmasını sınar.
    public static void main(String[] args) throws Exception {
        checkFrames();
        Api api = new Api(args[0]);
        Config cfg = api.initial();
        var t1 = new Device("T1", cfg, new Saved(), (state, crash) -> Unit.INSTANCE);
        var t2 = new Device("T2", cfg, new Saved(), (state, crash) -> Unit.INSTANCE);
        for (var device : List.of(t2, t1)) {
            var command = CoreKt.parse("{\"tur\":\"ODUNC\",\"qr\":\"EKP-E1-18\"}");
            command.addProperty("kullanici", device == t2 ? "u2" : "u1");
            device.record(command);
            var batch = device.batch(0);
            var response = api.sync(batch);
            if (device == t1 && !device.reversals(response).get(0).getIslem_id().equals("T2-1"))
                throw new AssertionError("Expected reversal of T2-1");
            device.accept(batch, response);
        }
        var update = api.sync(t2.batch(0));
        if (t2.reversals(update).size() != 1) throw new AssertionError("Missing reversal");
        t2.accept(t2.batch(0), update);
        if (!"u1".equals(t2.localView().getOwners().get("E1"))) throw new AssertionError("Owner");
        System.out.println("Two devices and reversal: OK");

        t2.record(CoreKt.parse("{\"tur\":\"TUKET\",\"malzeme\":\"M1\",\"adet\":1}"));
        var json = CoreKt.getJson();
        Files.writeString(Path.of(args[1]), json.toJson(t2.getSaved()));
        api.sync(t2.batch(5)); // Yanıtı yok sayıp cihazı kayıtlı durumdan yeniden açıyoruz.
        var restored = json.fromJson(Files.readString(Path.of(args[1])), Saved.class);
        var after = new Device("T2", cfg, restored, (state, crash) -> Unit.INSTANCE);
        var retry = after.batch(10);
        var result = api.sync(retry);
        if (result.getDuplicates() != 1 || result.getAdded() != 0) throw new AssertionError("Duplicate");
        after.accept(retry, result);
        if (after.localView().getStock().get("M1") != 1L) throw new AssertionError("Stock");
        if (!after.getSaved().getPending().isEmpty()) throw new AssertionError("Pending retry");
        after.record(CoreKt.parse("{\"tur\":\"STOK_EKLE\",\"malzeme\":\"M2\",\"adet\":2}"));
        Files.writeString(Path.of(args[2]), json.toJson(after.getSaved()));
        System.out.println("Lost response and restart: OK");
        // Mevcut tabletin kuyruğunu silmeden pil ve mobil paket sınırını değiştir.
        var changed = api.initial();
        var settings = changed.getRaw().getAsJsonObject("ayarlar");
        settings.addProperty("pil_esigi", 35);
        settings.addProperty("mobil_paket", 1);
        after.record(CoreKt.parse("{\"tur\":\"STOK_EKLE\",\"malzeme\":\"M2\",\"adet\":1}"));
        after.setNetwork("MOBIL");
        var saved = after.getSaved();
        after.refreshConfig(changed, () -> true);
        if (saved != after.getSaved()) throw new AssertionError("Kuyruk değişti");
        after.setBattery(34);
        try {
            after.batch(15);
            throw new AssertionError("Pil eşiği");
        } catch (Rule expected) {
            if (!"PIL_DUSUK".equals(expected.getCode())) throw expected;
        }
        after.setBattery(35);
        if (after.batch(15).size() != 1) throw new AssertionError("Mobil paket");
        try {
            after.refreshConfig(cfg, () -> false);
            throw new AssertionError("Kayıt hatası");
        } catch (IllegalStateException expected) {
            if (after.batch(15).size() != 1) throw new AssertionError("Eski ayarlar korunmadı");
        }
        System.out.println("Settings refresh, persistence failure and queue: OK");
    }
}
