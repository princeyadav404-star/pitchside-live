package com.pitchside.backend.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import com.pitchside.backend.entity.BallEvent;
import com.pitchside.backend.entity.Match;
import com.pitchside.backend.repository.BallEventRepository;
import com.pitchside.backend.websocket.MatchRawWebSocketHandler;

@Service
@Slf4j
public class AiService {

    private static final Pattern ABUSIVE_PATTERN = Pattern.compile(
            "\\b(idiot|stupid|moron|loser|bastard|fuck|fucking|shit|bitch|asshole|slut|whore|kill yourself|hate you|racist|slur|dumbass|jerk|scam|trash)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private final String apiKey;
    private final String model;
    private final ObjectMapper objectMapper;
    private final BallEventRepository ballEventRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final MatchRawWebSocketHandler rawWebSocketHandler;
    private final HttpClient httpClient;

    public AiService(
            @Value("${GEMINI_API_KEY:}") String apiKey,
            @Value("${GEMINI_MODEL:gemini-2.0-flash}") String model,
            ObjectMapper objectMapper,
            BallEventRepository ballEventRepository,
            SimpMessagingTemplate messagingTemplate,
            MatchRawWebSocketHandler rawWebSocketHandler
    ) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null || model.isBlank() ? "gemini-2.0-flash" : model.trim();
        this.objectMapper = objectMapper;
        this.ballEventRepository = ballEventRepository;
        this.messagingTemplate = messagingTemplate;
        this.rawWebSocketHandler = rawWebSocketHandler;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(4))
                .build();
    }

    @Async
    public void generateBallCommentaryAsync(Long ballEventId, Long matchId, BallEvent snapshot) {
        try {
            String line = generateBallCommentary(snapshot);
            if (ballEventId != null) {
                ballEventRepository.findById(ballEventId).ifPresent(entity -> {
                    entity.setAiCommentary(line);
                    ballEventRepository.save(entity);
                });
            }
            Map<String, Object> payload = Map.of(
                    "type", "ai_commentary",
                    "ballId", ballEventId == null ? 0L : ballEventId,
                    "seq", snapshot.getSeq(),
                    "aiCommentary", line
            );
            messagingTemplate.convertAndSend("/topic/matches/" + matchId + "/commentary", (Object) payload);
            rawWebSocketHandler.broadcastAiCommentary(matchId, ballEventId, snapshot.getSeq(), line);
        } catch (Exception ex) {
            log.debug("Async AI commentary generation failed for ball {}: {}", ballEventId, ex.getMessage());
        }
    }

    public String generateBallCommentary(BallEvent ball) {
        String prompt = String.format(
                "Write exactly one crisp, exciting cricket commentary sentence (max 18 words) using ONLY this ball fact: over=%s, runs=%d, isWicket=%s, extraType=%s. Do not invent player names.",
                ball.getOverNumber(),
                ball.getRuns(),
                ball.isWicket(),
                ball.getExtraType() == null ? "NONE" : ball.getExtraType()
        );
        return callGemini(prompt).orElseGet(() -> fallbackBallCommentary(ball));
    }

    public boolean isAbusive(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        if (ABUSIVE_PATTERN.matcher(text).find()) {
            return true;
        }
        if (apiKey.isEmpty()) {
            return false;
        }
        String prompt = "Classify the following live cricket fan chat message for abuse, hate speech, harassment, or profanity. Reply ONLY with 'ABUSIVE' or 'OK'. Message: " + text;
        return callGemini(prompt)
                .map(resp -> resp.trim().toUpperCase(Locale.ROOT).startsWith("ABUSIVE"))
                .orElse(false);
    }

    public String answerMatchQuestion(Match match, List<BallEvent> balls, String question) {
        String facts = buildMatchFacts(match, balls);
        String prompt = "You are a factual cricket assistant for Krikbuzz Live.\n"
                + "STRICT RULES:\n"
                + "1. Answer ONLY using the stored match facts below.\n"
                + "2. Never invent player names, venues, toss results, weather, or statistics not present in the facts.\n"
                + "3. If the stored facts cannot answer the question, politely state that the stored match data does not include that information.\n\n"
                + "MATCH FACTS:\n" + facts + "\n\n"
                + "QUESTION: " + question;

        return callGemini(prompt).orElseGet(() -> fallbackAnswer(match, balls, question));
    }

    String buildMatchFacts(Match match, List<BallEvent> balls) {
        int fours = 0;
        int sixes = 0;
        int wides = 0;
        int noBalls = 0;
        int dots = 0;
        int wickets = 0;
        for (BallEvent b : balls) {
            if (b.isWicket()) wickets++;
            if ("WIDE".equalsIgnoreCase(b.getExtraType())) wides++;
            else if ("NO_BALL".equalsIgnoreCase(b.getExtraType())) noBalls++;
            if (b.getRuns() == 4) fours++;
            else if (b.getRuns() == 6) sixes++;
            else if (b.getRuns() == 0 && b.getExtraType() == null && !b.isWicket()) dots++;
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Title: ").append(match.getTitle()).append('\n');
        sb.append("Teams: ").append(match.getTeamA()).append(" vs ").append(match.getTeamB()).append('\n');
        sb.append("Status: ").append(match.getStatus()).append('\n');
        sb.append("Innings: ").append(match.getInnings() == null ? 1 : match.getInnings()).append('\n');
        sb.append("Score: ").append(match.getScoreA() == null ? "0/0" : match.getScoreA()).append('\n');
        sb.append("Overs: ").append(match.getOversA() == null ? "0.0" : match.getOversA()).append('\n');
        sb.append("Run Rate: ").append(String.format(Locale.US, "%.2f", match.getRunRate() == null ? 0.0 : match.getRunRate())).append('\n');
        sb.append("Recorded balls: ").append(balls.size()).append('\n');
        sb.append("Fours: ").append(fours).append(", Sixes: ").append(sixes)
                .append(", Dots: ").append(dots)
                .append(", Wickets in log: ").append(wickets)
                .append(", Wides: ").append(wides)
                .append(", No-balls: ").append(noBalls).append('\n');

        int start = Math.max(0, balls.size() - 6);
        if (!balls.isEmpty()) {
            sb.append("Latest deliveries:\n");
            for (int i = start; i < balls.size(); i++) {
                BallEvent b = balls.get(i);
                sb.append("- ").append(b.getOverNumber()).append(": ")
                        .append(b.getRuns()).append(" run(s)")
                        .append(b.isWicket() ? " [WICKET]" : "")
                        .append(b.getExtraType() != null ? " [" + b.getExtraType() + "]" : "")
                        .append(" - ").append(b.getCommentary() == null ? "" : b.getCommentary())
                        .append('\n');
            }
        }
        return sb.toString();
    }

    String fallbackAnswer(Match match, List<BallEvent> balls, String question) {
        String q = question == null ? "" : question.toLowerCase(Locale.ROOT);
        String score = match.getScoreA() == null ? "0/0" : match.getScoreA();
        String overs = match.getOversA() == null ? "0.0" : match.getOversA();
        double rr = match.getRunRate() == null ? 0.0 : match.getRunRate();

        if (q.contains("who") || q.contains("player") || q.contains("batsman") || q.contains("batter")
                || q.contains("bowler") || q.contains("captain") || q.contains("stadium")
                || q.contains("venue") || q.contains("weather") || q.contains("toss") || q.contains("pitch")) {
            return "Sorry, the stored match data for " + match.getTitle()
                    + " only includes team scores, overs, run rate, and ball-by-ball events — it does not contain player names, venue, toss, or weather details.";
        }

        long fours = balls.stream().filter(b -> b.getRuns() == 4).count();
        long sixes = balls.stream().filter(b -> b.getRuns() == 6).count();
        long wides = balls.stream().filter(b -> "WIDE".equalsIgnoreCase(b.getExtraType())).count();
        long noBalls = balls.stream().filter(b -> "NO_BALL".equalsIgnoreCase(b.getExtraType())).count();

        if (q.contains("score") || q.contains("summary") || q.contains("status")) {
            return String.format(Locale.US, "%s (%s vs %s) is %s at %s after %s overs (run rate %.2f).",
                    match.getTitle(), match.getTeamA(), match.getTeamB(), match.getStatus(), score, overs, rr);
        }
        if (q.contains("run rate") || q.contains("rate") || q.contains("rr")) {
            return String.format(Locale.US, "The current run rate for %s is %.2f (%s in %s overs).",
                    match.getTeamA(), rr, score, overs);
        }
        if (q.contains("over")) {
            return String.format(Locale.US, "%s is currently at %s overs with score %s.",
                    match.getTeamA(), overs, score);
        }
        if (q.contains("four") || q.contains("4") || q.contains("six") || q.contains("6") || q.contains("boundar")) {
            return String.format(Locale.US, "In the %d recorded deliveries, there have been %d fours and %d sixes.",
                    balls.size(), fours, sixes);
        }
        if (q.contains("wicket") || q.contains("out")) {
            int wk = match.getWickets() == null ? 0 : match.getWickets();
            return String.format(Locale.US, "%s has lost %d wicket(s) so far (score %s in %s overs).",
                    match.getTeamA(), wk, score, overs);
        }
        if (q.contains("wide") || q.contains("no ball") || q.contains("no-ball") || q.contains("extra")) {
            return String.format(Locale.US, "Recorded extras so far: %d wide(s) and %d no-ball(s).", wides, noBalls);
        }
        if (q.contains("last") || q.contains("latest") || q.contains("recent")) {
            if (balls.isEmpty()) {
                return "No deliveries have been recorded yet for " + match.getTitle() + ".";
            }
            BallEvent last = balls.get(balls.size() - 1);
            return String.format(Locale.US, "Latest delivery (%s): %d run(s)%s%s — %s",
                    last.getOverNumber(),
                    last.getRuns(),
                    last.isWicket() ? ", WICKET" : "",
                    last.getExtraType() != null ? ", " + last.getExtraType() : "",
                    last.getCommentary() == null ? "" : last.getCommentary());
        }

        return String.format(Locale.US,
                "I can only answer from the stored match data. Currently %s is %s in %s overs (run rate %.2f) across %d recorded deliveries (%d fours, %d sixes). Please ask about the score, overs, run rate, wickets, boundaries, extras, or latest ball.",
                match.getTeamA(), score, overs, rr, balls.size(), fours, sixes);
    }

    private String fallbackBallCommentary(BallEvent ball) {
        if (ball.isWicket()) {
            return "Big moment at " + ball.getOverNumber() + " — wicket falls and the innings takes a sharp turn!";
        }
        if ("WIDE".equalsIgnoreCase(ball.getExtraType())) {
            return "Strays off line at " + ball.getOverNumber() + " for a wide and extra run.";
        }
        if ("NO_BALL".equalsIgnoreCase(ball.getExtraType())) {
            return "Oversteps at " + ball.getOverNumber() + " — no-ball signaled with " + ball.getRuns() + " run(s).";
        }
        return switch (ball.getRuns()) {
            case 6 -> "Huge maximum at " + ball.getOverNumber() + " — launched cleanly for six!";
            case 4 -> "Crisp boundary at " + ball.getOverNumber() + " — races away for four!";
            case 0 -> "Tidy dot delivery at " + ball.getOverNumber() + ", pressure building.";
            default -> ball.getRuns() + " run(s) picked up neatly at " + ball.getOverNumber() + ".";
        };
    }

    private Optional<String> callGemini(String prompt) {
        if (apiKey.isEmpty()) {
            return Optional.empty();
        }
        try {
            String url = "https://generativelanguage.googleapis.com/v1beta/models/" + model
                    + ":generateContent?key=" + apiKey;
            Map<String, Object> body = Map.of(
                    "contents", List.of(
                            Map.of("parts", List.of(Map.of("text", prompt)))
                    ),
                    "generationConfig", Map.of("temperature", 0.2, "maxOutputTokens", 180)
            );
            String jsonBody = objectMapper.writeValueAsString(body);
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(6))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.debug("Gemini API returned HTTP {}", response.statusCode());
                return Optional.empty();
            }

            Map<String, Object> parsed = objectMapper.readValue(
                    response.body(),
                    new TypeReference<Map<String, Object>>() {
                    }
            );
            Object candidatesObj = parsed.get("candidates");
            if (!(candidatesObj instanceof List<?> candidates) || candidates.isEmpty()) {
                return Optional.empty();
            }
            Object first = candidates.get(0);
            if (!(first instanceof Map<?, ?> firstMap)) {
                return Optional.empty();
            }
            Object contentObj = firstMap.get("content");
            if (!(contentObj instanceof Map<?, ?> contentMap)) {
                return Optional.empty();
            }
            Object partsObj = contentMap.get("parts");
            if (!(partsObj instanceof List<?> parts) || parts.isEmpty()) {
                return Optional.empty();
            }
            Object part0 = parts.get(0);
            if (part0 instanceof Map<?, ?> partMap && partMap.get("text") instanceof String text) {
                return Optional.of(text.trim());
            }
            return Optional.empty();
        } catch (Exception ex) {
            log.debug("Gemini call failed, using fallback: {}", ex.getMessage());
            return Optional.empty();
        }
    }
}
