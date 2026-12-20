package traffic.demo;

import traffic.dsl.PolicyParser;
import traffic.grid.RoadNetwork;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Generates a static HTML visualization of the default city and supplied rules. */
public final class Main {
    private Main() {
    }

    /**
     * Writes a demo HTML file.
     * Requires: {@code args} is non-null; optional first and second values are rule and output paths.
     * Effects: reads the rules and bundled assets, then creates or replaces the selected output file.
     * @param args optional rule path and output path
     * @throws IOException if a rules file, asset, or output cannot be read or written
     * @throws NullPointerException if {@code args} is null
     * @throws IllegalArgumentException if parsed rules are invalid or demo data cannot be encoded
     */
    public static void main(String[] args) throws IOException {
        Path rules = Path.of(args.length > 0 ? args[0] : "rules/traffic.rules");
        Path output = Path.of(args.length > 1 ? args[1] : "target/traffic-demo.html").toAbsolutePath();
        RoadNetwork network = RoadNetwork.defaultCity();
        var parsed = PolicyParser.parse(Files.readString(rules), network.nodes());
        if (!parsed.ok()) {
            throw new IllegalArgumentException("Invalid traffic policy:\n" + String.join("\n", parsed.errors()));
        }

        String html = resource("index.html")
                .replace("<!-- DEMO_STYLES -->", "<style>" + resource("style.css") + "</style>")
                .replace("<!-- DEMO_SCRIPT -->", "<script>" + resource("app.js") + "</script>")
                .replace("<!-- DEMO_DATA -->", toJson(DemoScenarios.capture(network, parsed.rules())));
        Files.createDirectories(output.getParent());
        Files.writeString(output, html);
        System.out.println("Traffic demo ready: " + output.toUri());
    }

    private static String resource(String name) throws IOException {
        try (var stream = Main.class.getResourceAsStream(name)) {
            if (stream == null) {
                throw new IOException("Missing demo resource: " + name);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    // Encode the limited set of values used by the demo and escape '<' for the inline data block.
    private static String toJson(Object value) {
        if (value instanceof Map<?, ?> map) {
            var fields = new java.util.StringJoiner(",", "{", "}");
            map.forEach((key, item) -> fields.add(toJson(key) + ":" + toJson(item)));
            return fields.toString();
        }
        if (value instanceof Iterable<?> list) {
            var items = new java.util.StringJoiner(",", "[", "]");
            list.forEach(item -> items.add(toJson(item)));
            return items.toString();
        }
        if (value instanceof Boolean || value instanceof Number) {
            return value.toString();
        }
        if (value instanceof String text) {
            StringBuilder encoded = new StringBuilder("\"");
            for (char c : text.toCharArray()) {
                switch (c) {
                    case '"', '\\' -> encoded.append('\\').append(c);
                    case '<' -> encoded.append("\\u003c");
                    default -> {
                        if (c < ' ') {
                            encoded.append(String.format("\\u%04x", (int) c));
                        } else {
                            encoded.append(c);
                        }
                    }
                }
            }
            return encoded.append('"').toString();
        }
        throw new IllegalArgumentException("Unsupported demo data: " + value);
    }
}
