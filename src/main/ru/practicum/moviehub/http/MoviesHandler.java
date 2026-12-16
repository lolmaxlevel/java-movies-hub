package ru.practicum.moviehub.http;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.sun.net.httpserver.HttpExchange;
import ru.practicum.moviehub.api.ErrorResponse;
import ru.practicum.moviehub.model.Movie;
import ru.practicum.moviehub.store.MoviesStore;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;

public class MoviesHandler extends BaseHttpHandler {
    private static final String MOVIES_PATH = "/movies";
    private static final int MIN_YEAR = 1888;
    private static final int MAX_TITLE_LENGTH = 100;

    private final MoviesStore store;

    public MoviesHandler(MoviesStore store) {
        this.store = store;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            if (path.equals(MOVIES_PATH)) {
                handleCollection(exchange);
                return;
            }
            if (path.startsWith(MOVIES_PATH + "/")) {
                String rawId = path.substring(MOVIES_PATH.length() + 1);
                if (!rawId.isEmpty() && !rawId.contains("/")) {
                    handleMovie(exchange, rawId);
                    return;
                }
            }
            sendError(exchange, 404, "Путь не найден");
        }
    }

    private void handleCollection(HttpExchange exchange) throws IOException {
        switch (exchange.getRequestMethod()) {
            case "GET" -> listMovies(exchange);
            case "POST" -> addMovie(exchange);
            default -> methodNotAllowed(exchange, "GET, POST");
        }
    }

    private void listMovies(HttpExchange exchange) throws IOException {
        String query = exchange.getRequestURI().getQuery();
        if (query == null) {
            sendJson(exchange, 200, GSON.toJson(store.findAll()));
            return;
        }

        String rawYear = query.startsWith("year=") ? query.substring("year=".length()) : "";
        int year;
        try {
            year = Integer.parseInt(rawYear);
        } catch (NumberFormatException e) {
            sendError(exchange, 400, "Некорректный параметр запроса — 'year'");
            return;
        }

        List<Movie> movies = store.findAll().stream()
                .filter(movie -> movie.year() == year)
                .toList();
        sendJson(exchange, 200, GSON.toJson(movies));
    }

    private void addMovie(HttpExchange exchange) throws IOException {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null
                || !contentType.split(";", 2)[0].trim().equalsIgnoreCase("application/json")) {
            sendError(exchange, 415, "Ожидается Content-Type: application/json");
            return;
        }

        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        JsonObject data;
        try {
            data = readMovieJson(body);
        } catch (IOException e) {
            sendError(exchange, 400, "Некорректный JSON");
            return;
        }

        List<String> details = new ArrayList<>();
        String title = readTitle(data, details);
        int year = readYear(data, details);
        if (!details.isEmpty()) {
            sendJson(exchange, 422, GSON.toJson(new ErrorResponse("Ошибка валидации", details)));
            return;
        }

        Movie movie = store.add(title, year);
        sendJson(exchange, 201, GSON.toJson(movie));
    }

    private JsonObject readMovieJson(String body) throws IOException {
        try (JsonReader reader = new JsonReader(new StringReader(body))) {
            JsonElement value = GSON.getAdapter(JsonElement.class).read(reader);
            if (!value.isJsonObject() || reader.peek() != JsonToken.END_DOCUMENT) {
                throw new IOException("Ожидается один JSON-объект");
            }
            return value.getAsJsonObject();
        }
    }

    private String readTitle(JsonObject data, List<String> details) {
        JsonElement value = data.get("title");
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            details.add("название должно быть строкой");
            return "";
        }

        String title = value.getAsString();
        if (title.isBlank()) {
            details.add("название не должно быть пустым");
        } else if (title.codePointCount(0, title.length()) > MAX_TITLE_LENGTH) {
            details.add("название должно содержать не более " + MAX_TITLE_LENGTH + " символов");
        }
        return title;
    }

    private int readYear(JsonObject data, List<String> details) {
        JsonElement value = data.get("year");
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            details.add("год должен быть целым числом");
            return 0;
        }

        int year;
        try {
            year = value.getAsBigDecimal().intValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            details.add("год должен быть целым числом");
            return 0;
        }

        int maxYear = Year.now().getValue() + 1;
        if (year < MIN_YEAR || year > maxYear) {
            details.add("год должен быть между " + MIN_YEAR + " и " + maxYear);
        }
        return year;
    }

    private void handleMovie(HttpExchange exchange, String rawId) throws IOException {
        String method = exchange.getRequestMethod();
        if (!method.equals("GET") && !method.equals("DELETE")) {
            methodNotAllowed(exchange, "GET, DELETE");
            return;
        }

        int id;
        try {
            id = Integer.parseInt(rawId);
        } catch (NumberFormatException e) {
            sendError(exchange, 400, "Некорректный ID");
            return;
        }

        if (method.equals("DELETE")) {
            if (store.delete(id)) {
                sendNoContent(exchange);
            } else {
                sendError(exchange, 404, "Фильм не найден");
            }
            return;
        }

        Movie movie = store.findById(id);
        if (movie == null) {
            sendError(exchange, 404, "Фильм не найден");
        } else {
            sendJson(exchange, 200, GSON.toJson(movie));
        }
    }

    private void methodNotAllowed(HttpExchange exchange, String allowedMethods) throws IOException {
        exchange.getResponseHeaders().set("Allow", allowedMethods);
        sendError(exchange, 405, "Метод не поддерживается");
    }
}
