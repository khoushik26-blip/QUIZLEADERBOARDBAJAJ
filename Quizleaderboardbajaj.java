import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.*;
import java.util.regex.*;

public class QuizLeaderboard {

    private static final String BASE_URL    = "https://devapigw.vidalhealthtpa.com/srm-quiz-task";
    private static final String REG_NO      = "RA2311042020009"; 
    private static final int    TOTAL_POLLS = 10;
    private static final long   DELAY_MS    = 5_000L;

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    public static void main(String[] args) throws Exception {

        Map<String, Integer> deduplicatedEvents = new LinkedHashMap<>();

        System.out.println("=== Starting Quiz Leaderboard System ===\n");

        for (int poll = 0; poll < TOTAL_POLLS; poll++) {
            System.out.printf("Polling %d/%d ...%n", poll + 1, TOTAL_POLLS);

            String url = BASE_URL + "/quiz/messages?regNo=" + REG_NO + "&poll=" + poll;

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .GET()
                    .header("Accept", "application/json")
                    .build();

            try {
                HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());

                if (response.statusCode() != 200) {
                    System.err.println("  ERROR: HTTP " + response.statusCode());
                } else {
                    String body = response.body();
                    String setId = extractField(body, "setId");
                    List<String[]> events = extractEvents(body);

                    int newEvents = 0, dupEvents = 0;
                    for (String[] event : events) {
                        String roundId     = event[0];
                        String participant = event[1];
                        int    score       = Integer.parseInt(event[2]);
                        String key         = roundId + "|" + participant;

                        if (deduplicatedEvents.containsKey(key)) {
                            dupEvents++;
                        } else {
                            deduplicatedEvents.put(key, score);
                            newEvents++;
                        }
                    }

                    System.out.printf("  setId=%s | New: %d | Duplicates ignored: %d%n",
                            setId, newEvents, dupEvents);
                }
            } catch (Exception e) {
                System.err.println("  Request failed: " + e.getMessage());
            }

            if (poll < TOTAL_POLLS - 1) {
                System.out.printf("  Waiting 5 seconds...%n%n");
                Thread.sleep(DELAY_MS);
            }
        }

        System.out.println("\n=== Polling Complete ===");
        System.out.println("Total unique events: " + deduplicatedEvents.size());

        Map<String, Integer> scoreboard = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : deduplicatedEvents.entrySet()) {
            String participant = entry.getKey().split("\\|", 2)[1];
            scoreboard.merge(participant, entry.getValue(), Integer::sum);
        }

        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(scoreboard.entrySet());
        sorted.sort((a, b) -> b.getValue() - a.getValue());

        System.out.println("\n=== LEADERBOARD ===");
        System.out.printf("%-5s %-20s %s%n", "Rank", "Participant", "Total Score");
        System.out.println("-".repeat(40));

        int grandTotal = 0, rank = 1;
        StringBuilder leaderboardJson = new StringBuilder("[");

        for (Map.Entry<String, Integer> entry : sorted) {
            String participant = entry.getKey();
            int    totalScore  = entry.getValue();
            grandTotal += totalScore;

            System.out.printf("%-5d %-20s %d%n", rank++, participant, totalScore);

            if (leaderboardJson.length() > 1) leaderboardJson.append(",");
            leaderboardJson.append(String.format(
                "{\"participant\":\"%s\",\"totalScore\":%d}", participant, totalScore));
        }
        leaderboardJson.append("]");

        System.out.println("-".repeat(40));
        System.out.println("Grand Total: " + grandTotal);

        String submitBody = String.format(
            "{\"regNo\":\"%s\",\"leaderboard\":%s}", REG_NO, leaderboardJson);

        System.out.println("\n=== Submitting Leaderboard ===");

        HttpRequest submitRequest = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + "/quiz/submit"))
                .POST(HttpRequest.BodyPublishers.ofString(submitBody))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .build();

        HttpResponse<String> submitResponse = HTTP.send(submitRequest,
                HttpResponse.BodyHandlers.ofString());

        System.out.println("\n=== Result ===");
        System.out.println("HTTP Status : " + submitResponse.statusCode());
        System.out.println("Response    : " + submitResponse.body());

        String result = submitResponse.body();
        System.out.println("\nisCorrect     : " + extractField(result, "isCorrect"));
        System.out.println("isIdempotent  : " + extractField(result, "isIdempotent"));
        System.out.println("submittedTotal: " + extractField(result, "submittedTotal"));
        System.out.println("expectedTotal : " + extractField(result, "expectedTotal"));
        System.out.println("message       : " + extractField(result, "message"));
    }

    private static String extractField(String json, String key) {
        Pattern p = Pattern.compile("\"" + key + "\"\\s*:\\s*\"?([^,}\"]+)\"?");
        Matcher m = p.matcher(json);
        return m.find() ? m.group(1).trim() : "";
    }

    private static List<String[]> extractEvents(String json) {
        List<String[]> events = new ArrayList<>();
        int start = json.indexOf("\"events\"");
        if (start == -1) return events;
        int bracketStart = json.indexOf('[', start);
        int bracketEnd   = findClosingBracket(json, bracketStart);
        if (bracketStart == -1 || bracketEnd == -1) return events;
        String eventsJson = json.substring(bracketStart, bracketEnd + 1);
        Pattern objPattern = Pattern.compile("\\{([^}]+)\\}");
        Matcher objMatcher = objPattern.matcher(eventsJson);
        while (objMatcher.find()) {
            String obj = objMatcher.group(1);
            String roundId     = extractField("{" + obj + "}", "roundId");
            String participant = extractField("{" + obj + "}", "participant");
            String score       = extractField("{" + obj + "}", "score");
            if (!roundId.isEmpty() && !participant.isEmpty() && !score.isEmpty()) {
                events.add(new String[]{roundId, participant, score});
            }
        }
        return events;
    }

    private static int findClosingBracket(String s, int startIndex) {
        int depth = 0;
        for (int i = startIndex; i < s.length(); i++) {
            if (s.charAt(i) == '[') depth++;
            else if (s.charAt(i) == ']') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }
}