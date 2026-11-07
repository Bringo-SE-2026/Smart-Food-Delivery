package org.example.fooddelivery.service;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@FunctionalInterface
public interface DeliveryMailSender {
    void send(String eventId, String recipient, String subject, String body);

    static DeliveryMailSender fromEnvironment() {
        if (Boolean.getBoolean("bringo.tests.disableDatabase")) return null;
        String token = System.getenv("BRINGO_MAIL_API_KEY");
        String from = System.getenv("BRINGO_MAIL_FROM");
        String namespace = System.getenv("BRINGO_MAIL_NAMESPACE");
        if (token == null || token.isBlank() || from == null || from.isBlank()
                || namespace == null || !namespace.matches("[A-Za-z0-9_-]{1,80}")) return null;

        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        return (eventId, recipient, subject, body) -> {
            JsonObject json = new JsonObject();
            json.addProperty("from", from);
            json.addProperty("to", recipient);
            json.addProperty("subject", subject);
            json.addProperty("text", body);
            HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.resend.com/emails"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json")
                    .header("Idempotency-Key", namespace + "/" + eventId)
                    .POST(HttpRequest.BodyPublishers.ofString(json.toString()))
                    .build();
            try {
                int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
                if (status < 200 || status >= 300) throw new IllegalStateException("Mail provider declined the request.");
            } catch (IOException failure) {
                throw new IllegalStateException("Mail provider could not be reached.", failure);
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Mail send interrupted.", failure);
            }
        };
    }
}
