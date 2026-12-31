package pl.domowka;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * Szyfruje zapis pokoju, zanim trafi na telefony: nikt nie podejrzy w nim cudzych miejsc ani nie dopisze sobie punktów.
 * Klucz musi przetrwać restart, więc domyślnie powstaje z klucza AI. Bez żadnego klucza zapis działa tylko do restartu.
 */
@Component
class SaveSeal {
    private static final int IV = 12;
    private final JsonMapper json;
    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec key;

    SaveSeal(JsonMapper json, @Value("${app.save-secret}") String secret) throws GeneralSecurityException {
        this.json = json;
        byte[] material = secret.getBytes(StandardCharsets.UTF_8);
        if (secret.isBlank()) random.nextBytes(material = new byte[32]);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(material, "HmacSHA256"));
        key = new SecretKeySpec(mac.doFinal("domowka: zapis pokoju".getBytes(StandardCharsets.UTF_8)), "AES");
    }

    String seal(RoomSave save) {
        try {
            byte[] iv = new byte[IV];
            random.nextBytes(iv);
            byte[] body = cipher(Cipher.ENCRYPT_MODE, iv).doFinal(json.writeValueAsBytes(save));
            byte[] out = Arrays.copyOf(iv, IV + body.length);
            System.arraycopy(body, 0, out, IV, body.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** null, gdy zapis jest uszkodzony, podrobiony albo zaszyfrowany innym kluczem. */
    RoomSave open(String text) {
        try {
            byte[] in = Base64.getDecoder().decode(text);
            if (in.length <= IV) return null;
            byte[] body = cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(in, IV)).doFinal(in, IV, in.length - IV);
            return json.readValue(body, RoomSave.class);
        } catch (GeneralSecurityException | RuntimeException e) {
            return null;
        }
    }

    private Cipher cipher(int mode, byte[] iv) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, key, new GCMParameterSpec(128, iv));
        return c;
    }
}
