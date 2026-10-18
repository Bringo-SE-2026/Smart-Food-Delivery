package org.example.fooddelivery.service;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

public class GeocodingService {

    private static final Logger LOGGER = Logger.getLogger(GeocodingService.class.getName());

    private GeocodingService() {

    }


    public static String getAddressFromCoordinates(double lat, double lon) {
        System.out.printf("📍 [Geocoding] Querying: Lat=%.5f, Lng=%.5f%n", lat, lon);

        try {
            String urlStr = String.format(Locale.US,
                    "https://nominatim.openstreetmap.org/reverse?format=json&lat=%f&lon=%f&zoom=18&addressdetails=1&accept-language=ar",
                    lat, lon);

            URL url = new URL(urlStr);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) BringoFoodDelivery/1.0");
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);

            if (conn.getResponseCode() == 200) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    StringBuilder response = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        response.append(line);
                    }

                    JsonObject json = JsonParser.parseString(response.toString()).getAsJsonObject();

                    if (json.has("address")) {
                        JsonObject addr = json.getAsJsonObject("address");

                        String city = extractDynamicCity(addr);

                        String areaOrStreet = extractStreetOrArea(addr);

                        if (!city.isEmpty() && !areaOrStreet.isEmpty()) {
                            return city + " - " + areaOrStreet;
                        } else if (!city.isEmpty()) {
                            return city;
                        } else if (!areaOrStreet.isEmpty()) {
                            return areaOrStreet;
                        }
                    }

                    if (json.has("display_name")) {
                        String fullName = json.get("display_name").getAsString();
                        String[] parts = fullName.split(",");
                        if (parts.length >= 2) {
                            return parts[1].trim() + " - " + parts[0].trim();
                        }
                        return parts[0].trim();
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Geocoding connection issue: {0}", e.getMessage());
        }

        return String.format(Locale.US, "موقعك (%.3f, %.3f)", lat, lon);
    }


    private static String extractDynamicCity(JsonObject addr) {
        if (addr.has("city")) {
            return addr.get("city").getAsString();
        }
        if (addr.has("town")) {
            return addr.get("town").getAsString();
        }
        if (addr.has("municipality")) {
            return addr.get("municipality").getAsString();
        }
        if (addr.has("village")) {
            return addr.get("village").getAsString();
        }
        if (addr.has("county")) {
            String county = addr.get("county").getAsString();
            return county.replace("محافظة ", "").trim();
        }
        if (addr.has("state_district")) {
            return addr.get("state_district").getAsString().replace("محافظة ", "").trim();
        }
        return "";
    }

    private static String extractStreetOrArea(JsonObject addr) {
        if (addr.has("road")) {
            return addr.get("road").getAsString();
        }
        if (addr.has("neighbourhood")) {
            return addr.get("neighbourhood").getAsString();
        }
        if (addr.has("quarter")) {
            return addr.get("quarter").getAsString();
        }
        if (addr.has("suburb")) {
            return addr.get("suburb").getAsString();
        }
        if (addr.has("residential")) {
            return addr.get("residential").getAsString();
        }
        return "";
    }
}