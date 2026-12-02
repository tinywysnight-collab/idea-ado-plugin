package dev.ado.idea;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

final class AzurePreview {
    static URI endpoint(String org, String project, String id) {
        if (!org.matches("[A-Za-z0-9][A-Za-z0-9-]*") || project.isBlank() || project.matches(".*[/\\\\?#].*")
                || project.equals(".") || project.equals("..") || !id.matches("[1-9][0-9]*"))
            throw new IllegalArgumentException("Enter an organization name, a project name and a positive pipeline ID.");
        String segment = URLEncoder.encode(project, StandardCharsets.UTF_8).replace("+", "%20");
        return URI.create("https://dev.azure.com/" + org + "/" + segment + "/_apis/pipelines/" + id + "/preview?api-version=7.1");
    }

    static JsonObject body(String yaml, String ref, JsonObject parameters) {
        var body = new JsonObject();
        body.addProperty("previewRun", true);
        body.addProperty("yamlOverride", yaml);
        body.add("templateParameters", parameters);
        if (!ref.isEmpty()) {
            var self = new JsonObject();
            self.addProperty("refName", ref.startsWith("refs/") ? ref : "refs/heads/" + ref);
            var repos = new JsonObject();
            repos.add("self", self);
            var resources = new JsonObject();
            resources.add("repositories", repos);
            body.add("resources", resources);
        }
        return body;
    }

    static String fetch(URI uri, char[] pat, JsonObject body) throws IOException, InterruptedException {
        byte[] auth = (":" + new String(pat)).getBytes(StandardCharsets.UTF_8);
        String header = "Basic " + Base64.getEncoder().encodeToString(auth);
        java.util.Arrays.fill(auth, (byte) 0);
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(45))
                .header("Authorization", header).header("Accept", "application/json")
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER).build()) {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return parseResponse(response.statusCode(), response.body());
        }
    }

    static String parseResponse(int status, String text) throws IOException {
        JsonObject json = null;
        try {
            var parsed = JsonParser.parseString(text);
            if (parsed.isJsonObject()) json = parsed.getAsJsonObject();
        } catch (com.google.gson.JsonParseException ignored) { }
        if (status != 200) {
            String message = json != null && json.has("message") && json.get("message").isJsonPrimitive()
                    ? json.get("message").getAsString() : "Check the project, pipeline ID and token permissions.";
            throw new IOException("Azure DevOps returned HTTP " + status + ". " + message.substring(0, Math.min(message.length(), 1600)));
        }
        if (json == null || !json.has("finalYaml") || !json.get("finalYaml").isJsonPrimitive())
            throw new IOException("Azure DevOps did not return finalYaml. Check the token and pipeline definition.");
        return json.get("finalYaml").getAsString();
    }
}
