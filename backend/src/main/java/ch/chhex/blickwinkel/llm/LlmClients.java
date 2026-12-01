package ch.chhex.blickwinkel.llm;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

/** Alle Anbieter nach Kurzname; Gutachter und Kategorisierer holen sich hier ihren. */
@Component
public class LlmClients {

    private final Map<String, LlmClient> byId;

    public LlmClients(List<LlmClient> clients) {
        this.byId = clients.stream().collect(Collectors.toMap(LlmClient::id, Function.identity()));
    }

    public Optional<LlmClient> get(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(byId.get(id.trim()));
    }
}
