package org.example.fooddelivery.service;

import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

import java.nio.charset.StandardCharsets;
import java.util.Properties;

@FunctionalInterface
public interface DeliveryMailSender {
    void send(String recipient, String subject, String body);

    static DeliveryMailSender fromEnvironment() {
        if (Boolean.getBoolean("bringo.tests.disableDatabase")) return null;
        String username = System.getenv("EMAIL_USERNAME");
        String password = System.getenv("EMAIL_PASSWORD");
        if (username == null || username.isBlank() || password == null || password.isBlank()) return null;

        Properties smtp = new Properties();
        smtp.setProperty("mail.smtp.host", "smtp.gmail.com");
        smtp.setProperty("mail.smtp.port", "587");
        smtp.setProperty("mail.smtp.auth", "true");
        smtp.setProperty("mail.smtp.starttls.enable", "true");
        smtp.setProperty("mail.smtp.starttls.required", "true");
        smtp.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        smtp.setProperty("mail.smtp.connectiontimeout", "5000");
        smtp.setProperty("mail.smtp.timeout", "10000");
        smtp.setProperty("mail.smtp.writetimeout", "10000");

        Session session = Session.getInstance(smtp);
        String from = username.trim();
        return (recipient, subject, body) -> {
            try {
                MimeMessage message = new MimeMessage(session);
                message.setFrom(new InternetAddress(from, true));
                message.setRecipient(MimeMessage.RecipientType.TO, new InternetAddress(recipient, true));
                message.setSubject(subject, StandardCharsets.UTF_8.name());
                message.setText(body, StandardCharsets.UTF_8.name());
                Transport.send(message, from, password);
            } catch (MessagingException failure) {
                throw new IllegalStateException("Delivery email could not be sent.", failure);
            }
        };
    }
}
