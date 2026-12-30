package pl.domowka;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Map;

/** Adres, pod który wchodzą goście, i kod QR z tym adresem. */
@RestController
class JoinController {
    private static final Logger log = LoggerFactory.getLogger(JoinController.class);

    private final String publicUrl;
    private final Environment env;

    JoinController(@Value("${app.public-url}") String publicUrl, Environment env) {
        this.publicUrl = publicUrl.strip().replaceAll("/+$", "");
        this.env = env;
    }

    @GetMapping("/api/info")
    Map<String, String> info() {
        return Map.of("publicUrl", publicUrl, "lanUrl", "http://" + lanAddress() + ":" + port());
    }

    /** Dla hostingu: sprawdza, czy program już wstał. */
    @GetMapping("/api/health")
    String health() {
        return "ok";
    }

    @GetMapping(value = "/api/qr", produces = "image/svg+xml")
    String qr(@RequestParam String d) throws WriterException {
        if (d.isEmpty() || d.length() > 200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        BitMatrix m = new QRCodeWriter().encode(d, BarcodeFormat.QR_CODE, 0, 0, Map.of(EncodeHintType.MARGIN, 2));
        StringBuilder path = new StringBuilder();
        for (int y = 0; y < m.getHeight(); y++)
            for (int x = 0; x < m.getWidth(); x++)
                if (m.get(x, y)) path.append('M').append(x).append(' ').append(y).append("h1v1h-1z");
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" shape-rendering=\"crispEdges\" viewBox=\"0 0 " + m.getWidth() + " "
                + m.getHeight() + "\"><path fill=\"#fff\" d=\"M0 0h" + m.getWidth() + "v" + m.getHeight() + "H0z\"/><path d=\"" + path + "\"/></svg>";
    }

    @EventListener(ApplicationReadyEvent.class)
    void printAddress() {
        log.info("Gotowe. Na tym komputerze: http://localhost:{}", port());
        log.info("Na telefonach w tej samej sieci Wi-Fi: {}", publicUrl.isEmpty() ? "http://" + lanAddress() + ":" + port() : publicUrl);
    }

    private String port() {
        return env.getProperty("local.server.port", "8080");
    }

    /** Adres karty sieciowej, przez którą komputer wychodzi do sieci (connect na UDP niczego nie wysyła). */
    private static String lanAddress() {
        try (DatagramSocket s = new DatagramSocket()) {
            s.connect(InetAddress.getByName("192.0.2.1"), 9);
            String ip = s.getLocalAddress().getHostAddress();
            if (!ip.equals("0.0.0.0")) return ip;
        } catch (Exception ignored) {
            // brak sieci
        }
        return "localhost";
    }
}
