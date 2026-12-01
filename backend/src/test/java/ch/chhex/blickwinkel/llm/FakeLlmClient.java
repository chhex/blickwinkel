package ch.chhex.blickwinkel.llm;

import java.util.ArrayList;
import java.util.List;

/** Für Tests: antwortet mit einem festen JSON und merkt sich die Anfragen. */
public class FakeLlmClient implements LlmClient {

    public final List<LlmRequest> requests = new ArrayList<>();
    private final String answer;
    private final boolean available;

    public FakeLlmClient(String answer) {
        this(answer, true);
    }

    public FakeLlmClient(String answer, boolean available) {
        this.answer = answer;
        this.available = available;
    }

    @Override
    public String id() {
        return "fake";
    }

    @Override
    public String label() {
        return "Fake";
    }

    @Override
    public String version() {
        return "fake-1/low";
    }

    @Override
    public boolean available() {
        return available;
    }

    @Override
    public LlmResponse complete(LlmRequest request) {
        requests.add(request);
        if (answer == null) {
            throw new LlmException("Anbieter nicht erreichbar.");
        }
        return new LlmResponse(answer, 1000, 400, 0.0003);
    }
}
