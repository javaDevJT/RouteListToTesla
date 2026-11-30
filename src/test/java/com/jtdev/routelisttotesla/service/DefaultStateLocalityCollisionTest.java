package com.jtdev.routelisttotesla.service;

import com.jtdev.routelisttotesla.model.PlaceCandidate;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultStateLocalityCollisionTest {
    private static final String TSV_HEADER =
            "level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext";

    @Test
    void appendsDefaultStateToBareFullStateNameLocalitiesRecognizedInThatState() {
        List<LocalityCase> cases = List.of(
                new LocalityCase("WASHINGTON", "MI"),
                new LocalityCase("WYOMING", "MI"),
                new LocalityCase("INDIANA", "PA"),
                new LocalityCase("VIRGINIA", "MN"),
                new LocalityCase("DELAWARE", "OH"),
                new LocalityCase("NEW YORK", "NY"));

        for (LocalityCase locality : cases) {
            assertTrue(PostalLocalityCatalog.recognizesLocality(locality.city(), locality.state()),
                    () -> locality.city() + " must remain a catalog locality in " + locality.state());
            String address = "123 Main St, " + locality.city();
            assertEquals(address + ", " + locality.state(),
                    AddressOcrService.withDefaultState(address, locality.state()), locality.city());
        }
    }

    @Test
    void leavesExplicitStateAndPostalSuffixesAndEmptyDefaultsUntouched() {
        assertEquals("123 Main St, Seattle, Washington",
                AddressOcrService.withDefaultState("123 Main St, Seattle, Washington", "MI"));
        assertEquals("123 Main St, Washington, MI",
                AddressOcrService.withDefaultState("123 Main St, Washington, MI", "OH"));
        assertEquals("123 Main St, Washington WA",
                AddressOcrService.withDefaultState("123 Main St, Washington WA", "MI"));
        assertEquals("123 Main St, Seattle, WA 98101, USA",
                AddressOcrService.withDefaultState("123 Main St, Seattle, WA 98101, USA", "MI"));
        assertEquals("123 Main St, Seattle, Washington 98101, United States",
                AddressOcrService.withDefaultState("123 Main St, Seattle, Washington 98101, United States", "MI"));
        assertEquals("123 Main St, Washington, MI 48094, USA",
                AddressOcrService.withDefaultState("123 Main St, Washington 48094, USA", "MI"));
        assertEquals("123 Main St, Washington",
                AddressOcrService.withDefaultState("123 Main St, Washington", ""));
        assertEquals("123 Main St, Washington",
                AddressOcrService.withDefaultState("123 Main St, Washington", null));
    }

    @Test
    void retainsSeparatelyDelimitedUnitsAndRequiresConsistentSuppliedZip() {
        assertEquals("123 Main St, Apt 4, Washington, MI",
                AddressOcrService.withDefaultState("123 Main St, Apt 4, Washington", "MI"));
        assertEquals("123 Main St, Suite B, Washington, MI 48094-1234, USA",
                AddressOcrService.withDefaultState("123 Main St, Suite B, Washington 48094-1234, USA", "MI"));
        assertEquals("123 Main St, Washington 98052",
                AddressOcrService.withDefaultState("123 Main St, Washington 98052", "MI"));
        assertEquals("123 Main St, Washington 99999, USA",
                AddressOcrService.withDefaultState("123 Main St, Washington 99999, USA", "MI"));
        assertEquals("123 Main St, Seattle, Apt 4, Washington",
                AddressOcrService.withDefaultState("123 Main St, Seattle, Apt 4, Washington", "MI"));
    }

    @Test
    void fixesAcadiaCandidateWithoutChangingItsOrderOrOcrEvidence() throws Exception {
        String tsv = tsv(
                word(1, 1, "7337"), word(1, 2, "ACADIA"), word(1, 3, "CT,"), word(1, 4, "WASHINGTON"),
                word(2, 1, "123"), word(2, 2, "MAIN"), word(2, 3, "ST,"), word(2, 4, "DETROIT,"), word(2, 5, "MI"));
        Map<String, Object> evidence = Map.of(
                "1", evidence(2, true, List.of(
                        reading("tesseract", "7337 ACADIA CT, WASHINGTON"),
                        reading("paddleocr", "7337 ACADIA CT, WASHINGTON"))),
                "2", evidence(3, false, List.of(
                        reading("tesseract", "123 MAIN ST, DETROIT, MI"),
                        reading("paddleocr", "123 MAIN ST, DETROIT, MI"),
                        reading("easyocr", "123 MAIN ST, DETROIT, MI"))));
        String output = new ObjectMapper().writeValueAsString(Map.of(
                "schemaVersion", 1,
                "engines", List.of("tesseract", "paddleocr", "easyocr"),
                "tsv", tsv,
                "lineEvidence", evidence));
        AddressOcrService service = new AddressOcrService("ocr-binary", "eng",
                ignored -> new AddressOcrService.ProcessResult(0, output, ""), false);

        List<PlaceCandidate> candidates = service.extractAddressCandidates(png(), "route.png", "MI");

        assertEquals(List.of(
                "7337 ACADIA CT, WASHINGTON, MI",
                "123 MAIN ST, DETROIT, MI"), candidates.stream().map(PlaceCandidate::text).toList());
        assertEquals(List.of(0, 1), candidates.stream().map(PlaceCandidate::lineIndex).toList());
        assertEquals(List.of("route.png", "route.png"), candidates.stream().map(PlaceCandidate::sourceImage).toList());
        assertEquals(List.of(2, 3), candidates.stream().map(PlaceCandidate::ocrAgreement).toList());
        assertTrue(candidates.get(0).ocrReviewRequired());
        assertFalse(candidates.get(1).ocrReviewRequired());
        assertEquals(List.of(
                "line 1 tesseract: 7337 ACADIA CT, WASHINGTON",
                "line 1 paddleocr: 7337 ACADIA CT, WASHINGTON"), candidates.get(0).ocrAlternatives());
    }

    private static String tsv(String... rows) {
        return TSV_HEADER + "\n" + String.join("\n", rows) + "\n";
    }

    private static String word(int line, int number, String text) {
        int left = (number - 1) * 30;
        int top = (line - 1) * 20;
        return "5\t1\t1\t1\t" + line + "\t" + number + "\t" + left + "\t" + top
                + "\t25\t10\t90\t" + text;
    }

    private static Map<String, Object> evidence(
            int agreement, boolean reviewRequired, List<Map<String, String>> alternatives) {
        return Map.of("agreement", agreement, "reviewRequired", reviewRequired, "alternatives", alternatives);
    }

    private static Map<String, String> reading(String engine, String text) {
        return Map.of("engine", engine, "text", text);
    }

    private static byte[] png() throws Exception {
        var image = new java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_RGB);
        try (var output = new java.io.ByteArrayOutputStream()) {
            javax.imageio.ImageIO.write(image, "png", output);
            return output.toByteArray();
        }
    }

    private record LocalityCase(String city, String state) {
    }
}
