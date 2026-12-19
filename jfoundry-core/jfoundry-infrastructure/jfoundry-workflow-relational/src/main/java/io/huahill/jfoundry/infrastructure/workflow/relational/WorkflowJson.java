package io.huahill.jfoundry.infrastructure.workflow.relational;

import tools.jackson.core.JsonToken;
import tools.jackson.core.json.JsonFactory;

import java.io.StringWriter;
import java.util.LinkedHashMap;
import java.util.Map;

final class WorkflowJson {
    private static final JsonFactory JSON = new JsonFactory();

    private WorkflowJson() {}

    static String encode(Map<String, ?> fields) {
        var result = new StringWriter();
        try (var json = JSON.createGenerator(result)) {
            json.writeStartObject();
            fields.forEach((key, value) -> json.writeStringProperty(key, value.toString()));
            json.writeEndObject();
        }
        return result.toString();
    }

    static Map<String, String> decode(String data) {
        var result = new LinkedHashMap<String, String>();
        try (var json = JSON.createParser(data)) {
            if (json.nextToken() != JsonToken.START_OBJECT) throw new IllegalArgumentException("Expected an object");
            while (json.nextToken() == JsonToken.PROPERTY_NAME) {
                String name = json.currentName();
                if (json.nextToken() != JsonToken.VALUE_STRING || result.putIfAbsent(name, json.getString()) != null) {
                    throw new IllegalArgumentException("Invalid workflow context entry: " + name);
                }
            }
            if (json.currentToken() != JsonToken.END_OBJECT || json.nextToken() != null) {
                throw new IllegalArgumentException("Invalid workflow data");
            }
        }
        return result;
    }
}
