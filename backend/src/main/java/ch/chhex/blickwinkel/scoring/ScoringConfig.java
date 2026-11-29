package ch.chhex.blickwinkel.scoring;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.yaml.snakeyaml.Yaml;

/** Lädt language-rules.yml beim Start; Fehler in der Datei brechen den Start mit Meldung ab. */
@Configuration
public class ScoringConfig {

    static final String RULES = "language-rules.yml";

    @Bean
    public ArticleScorer articleScorer() throws IOException {
        byte[] bytes;
        try (InputStream in = new ClassPathResource(RULES).getInputStream()) {
            bytes = in.readAllBytes();
        }
        Map<String, Object> root = new Yaml().load(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
        return new ArticleScorer(LanguageRules.fromMap(fingerprint(bytes), root));
    }

    /** Die ersten 12 Hex-Zeichen von SHA-256: ändert sich mit jeder Änderung der Datei. */
    static String fingerprint(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).substring(0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
