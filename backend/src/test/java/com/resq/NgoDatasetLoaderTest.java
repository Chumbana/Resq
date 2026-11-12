package com.resq;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class NgoDatasetLoaderTest {
    @Test
    void everyCityInNgoDatasetHasMapCoordinates() throws Exception {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new ClassPathResource("ngos.csv").getInputStream(), StandardCharsets.UTF_8))) {
            reader.readLine();
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                String[] columns = NgoDatasetLoader.parseCsvLine(line);
                assertNotNull(NgoDatasetLoader.cityCoords(columns[2]),
                        "Missing map coordinates for CSV city: " + columns[2]);
            }
        }
    }
}
