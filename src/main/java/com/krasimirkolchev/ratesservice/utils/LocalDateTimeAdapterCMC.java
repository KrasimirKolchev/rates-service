package com.krasimirkolchev.ratesservice.utils;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class LocalDateTimeAdapterCMC extends TypeAdapter<LocalDateTime> {
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    @Override
    public void write(JsonWriter jsonWriter, LocalDateTime localDateTime) throws IOException {
        if (localDateTime == null) {
            jsonWriter.nullValue();
            return;
        }
        jsonWriter.value(localDateTime.format(FORMATTER) + "Z");
    }

    @Override
    public LocalDateTime read(JsonReader jsonReader) throws IOException {
        String localDateTimeStr = jsonReader.nextString();
        if (localDateTimeStr.endsWith("Z")) {
            localDateTimeStr = localDateTimeStr.substring(0, localDateTimeStr.length() - 1);
        }
        return LocalDateTime.parse(localDateTimeStr, FORMATTER);
    }
}
