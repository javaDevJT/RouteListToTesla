package com.jtdev.routelisttotesla.service;

import com.jtdev.routelisttotesla.model.LocationResolution;
import com.jtdev.routelisttotesla.model.PlaceCandidate;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

class PostalCityDiscoveryTest {
    private static final String TEXT = "34904 BUNKER HILL DR, FARMINGTON, MI";
    private static final String DISCOVERY_ADDRESS = "34904 BUNKER HILL DR";
    private static final String DISCOVERY_COMPONENTS = "administrative_area:MI|country:US";
    private static final double LAT = 42.5008526;
    private static final double LON = -83.3944857;

    @Test
    void knownPostalCityDiscoveryUsesNeutralQueryAndRequiresExactReverseProof() throws Exception {
        String exact = streetResponse("bunker", "34904", "Bunker Hill Dr", "Farmington Hills",
                "Michigan", "MI", "United States", "US", "48331", "ROOFTOP", false,
                "street_address", LAT, LON, null);
        try (Fixture fixture = new Fixture(areaOnly(), exact, exact)) {
            PlaceCandidate input = new PlaceCandidate(TEXT, "normalized OCR value", "screen-01.png", 7,
                    0, 0, null, 2, true, List.of("34904 BUNKER HILL DR, FARMINGTON, MI"));
            PlaceCandidate result = fixture.resolve(input);

            assertEquals("bunker", result.pid());
            assertEquals(LAT, result.lat());
            assertEquals(LON, result.lon());
            assertEquals(TEXT, result.text());
            assertEquals("normalized OCR value", result.normalized());
            assertEquals("screen-01.png", result.sourceImage());
            assertEquals(7, result.lineIndex());
            assertEquals(2, result.ocrAgreement());
            assertTrue(result.ocrReviewRequired());
            assertEquals(List.of("34904 BUNKER HILL DR, FARMINGTON, MI"), result.ocrAlternatives());
            assertEquals(LocationResolution.Status.VERIFIED_BUILDING, result.resolution().status());
            assertEquals("corroborated_postal_locality", result.resolution().strategy());
            assertEquals("street-address-v22", result.resolution().policyVersion());
            assertNotNull(result.resolution().matchedAddress());
            assertTrue(result.resolution().matchedAddress().contains("Bunker Hill"));

            List<Map<String, String>> discovery = fixture.discoveryRequests();
            assertEquals(1, discovery.size());
            assertEquals(DISCOVERY_ADDRESS, discovery.getFirst().get("address"));
            assertEquals(DISCOVERY_COMPONENTS, discovery.getFirst().get("components"));
            assertTrue(fixture.requests().indexOf(discovery.getFirst()) >= 3,
                    "Postal-city discovery follows failed ordinary forms");
            assertEquals(1, fixture.reverseRequests().size(), "The same place must receive reverse-locality proof");
            assertTrue(fixture.requests().size() <= 8, "Keep the per-stop request budget");
            assertTrue(fixture.forwardRequests().stream().map(PostalCityDiscoveryTest::formKey).distinct().count() <= 6,
                    "Keep the per-stop query-form limit");
        }
    }

    @Test
    void directOriginalRooftopStaysOneCallAndZeroResultsDoNotTriggerDiscovery() throws Exception {
        String direct = streetResponse("original", "34904", "Bunker Hill Dr", "Farmington",
                "Michigan", "MI", "United States", "US", "48331", "ROOFTOP", false,
                "street_address", LAT, LON, null);
        try (Fixture fixture = new Fixture(direct, streetResponse("bunker", "34904", "Bunker Hill Dr",
                "Farmington Hills", "Michigan", "MI", "United States", "US", "48331", "ROOFTOP",
                false, "street_address", LAT, LON, null), direct)) {
            PlaceCandidate result = fixture.resolve(input(TEXT));
            assertEquals("original", result.pid());
            assertEquals(1, fixture.requests().size());
            assertTrue(fixture.discoveryRequests().isEmpty());
        }

        try (Fixture fixture = new Fixture(zeroResults(), streetResponse("bunker", "34904", "Bunker Hill Dr",
                "Farmington Hills", "Michigan", "MI", "United States", "US", "48331", "ROOFTOP",
                false, "street_address", LAT, LON, null), zeroResults())) {
            PlaceCandidate result = fixture.resolve(input(TEXT));
            assertNull(result.pid());
            assertTrue(fixture.discoveryRequests().isEmpty());
            assertTrue(fixture.reverseRequests().isEmpty());
        }
    }

    @Test
    void discoveryIsLimitedToUnitlessKnownPostalCitiesWithExplicitStateAndStreetSuffix() throws Exception {
        for (String text : List.of(
                "34904 BUNKER HILL DR, MI",
                "34904 BUNKER HILL DR, FARMINGTON",
                "34904 BUNKER HILL DR, UNKNOWNVILLE, MI",
                "34904 BUNKER HILL DR APT 6, FARMINGTON, MI",
                "34904 BUNKER HILL, FARMINGTON, MI")) {
            try (Fixture fixture = new Fixture(areaOnly(), streetResponse("bunker", "34904", "Bunker Hill Dr",
                    "Farmington Hills", "Michigan", "MI", "United States", "US", "48331", "ROOFTOP",
                    false, "street_address", LAT, LON, null), streetResponse("bunker", "34904",
                    "Bunker Hill Dr", "Farmington Hills", "Michigan", "MI", "United States", "US",
                    "48331", "ROOFTOP", false, "street_address", LAT, LON, null))) {
                PlaceCandidate result = fixture.resolve(input(text));
                assertNull(result.pid(), text);
                assertTrue(fixture.discoveryRequests().isEmpty(), text);
            }
        }
    }

    @Test
    void discoveryRejectsIncompleteOrConflictingRooftopEvidence() throws Exception {
        String exact = streetResponse("bunker", "34904", "Bunker Hill Dr", "Farmington Hills",
                "Michigan", "MI", "United States", "US", "48331", "ROOFTOP", false,
                "street_address", LAT, LON, null);
        List<String> invalidForwardEvidence = List.of(
                exact.replace("\"partial_match\":false", "\"partial_match\":true"),
                exact.replace("ROOFTOP", "APPROXIMATE"),
                exact.replace("ROOFTOP", "GEOMETRIC_CENTER"),
                exact.replace("34904", "34905"),
                exact.replace("Bunker Hill Dr", "Oak Street"),
                exact.replace("48331", "48330"),
                streetResponse("bunker", "34904", "Bunker Hill Dr", "Farmington Hills", "Ohio", "OH",
                        "United States", "US", "48331", "ROOFTOP", false, "street_address", LAT, LON, null),
                streetResponse("bunker", "34904", "Bunker Hill Dr", "Farmington Hills", "Michigan", "MI",
                        "Canada", "CA", "48331", "ROOFTOP", false, "street_address", LAT, LON, null),
                streetResponse("bunker", "34904", "Bunker Hill Dr", "Farmington Hills", "Michigan", "MI",
                        null, null, "48331", "ROOFTOP", false, "street_address", LAT, LON, null),
                streetResponse("bunker", "34904", "Bunker Hill Dr", "Farmington Hills", "Michigan", "MI",
                        "United States", "US", null, "ROOFTOP", false, "street_address", LAT, LON, null),
                streetResponse("bunker", "34904", "Bunker Hill Dr", "Farmington Hills", "Michigan", "MI",
                        "United States", "US", "48331", "ROOFTOP", false, "street_address", LAT, LON, "6"),
                streetResponse("bunker", "34904", "Bunker Hill Dr", "Farmington Hills", "Michigan", "MI",
                        "United States", "US", "48331", "ROOFTOP", false, "locality", LAT, LON, null),
                response(streetResult("bunker", "34904", "Bunker Hill Dr", "Farmington Hills", "Michigan",
                                "MI", "United States", "US", "48331", "ROOFTOP", false, "street_address",
                                LAT, LON, null)
                        + "," + streetResult("other", "34904", "Bunker Hill Dr", "Farmington Hills", "Michigan",
                                "MI", "United States", "US", "48331", "ROOFTOP", false, "street_address",
                                LAT, LON, null)));

        for (String invalid : invalidForwardEvidence) {
            assertRejectedAfterDiscovery(invalid, exact);
        }
    }

    @Test
    void discoveryRequiresSamePlaceIdAndReversePointWithinTwoMetres() throws Exception {
        String exact = streetResponse("bunker", "34904", "Bunker Hill Dr", "Farmington Hills",
                "Michigan", "MI", "United States", "US", "48331", "ROOFTOP", false,
                "street_address", LAT, LON, null);
        List<String> invalidReverseEvidence = List.of(
                zeroResults(),
                exact.replace("\"place_id\":\"bunker\"", "\"place_id\":\"different\""),
                exact.replace("\"lat\":42.5008526", "\"lat\":42.5010"));
        for (String reverse : invalidReverseEvidence) {
            try (Fixture fixture = new Fixture(areaOnly(), exact, reverse)) {
                PlaceCandidate result = fixture.resolve(input(TEXT));
                assertNull(result.pid(), reverse);
                assertFalse(result.resolution().navigable(), reverse);
                assertEquals(1, fixture.discoveryRequests().size());
                assertEquals(1, fixture.reverseRequests().size());
            }
        }
    }

    private static void assertRejectedAfterDiscovery(String discovery, String reverse) throws Exception {
        try (Fixture fixture = new Fixture(areaOnly(), discovery, reverse)) {
            PlaceCandidate result = fixture.resolve(input(TEXT));
            assertNull(result.pid(), discovery);
            assertFalse(result.resolution().navigable(), discovery);
            assertEquals(1, fixture.discoveryRequests().size(), "Fixture must reach the postal-city query");
        }
    }

    private static PlaceCandidate input(String text) {
        return new PlaceCandidate(text, text, "fixture.png", 0, 0, 0, null, 3, false, List.of());
    }

    private static String formKey(Map<String, String> request) {
        return request.getOrDefault("address", "") + "\u0000" + request.getOrDefault("components", "");
    }

    private static String areaOnly() {
        return response("{\"place_id\":\"farmington-area\",\"partial_match\":true,"
                + "\"formatted_address\":\"Farmington, MI, USA\",\"types\":[\"locality\",\"political\"],"
                + "\"address_components\":[" + component("Farmington", "Farmington", "locality") + ","
                + component("Michigan", "MI", "administrative_area_level_1") + ","
                + component("United States", "US", "country") + "],"
                + "\"geometry\":{\"location_type\":\"APPROXIMATE\",\"location\":{\"lat\":42.4645,\"lng\":-83.3763}}}");
    }

    private static String streetResponse(String pid, String number, String route, String city,
                                         String stateLong, String stateShort, String countryLong, String countryShort,
                                         String zip, String locationType, boolean partial, String resultType,
                                         double lat, double lon, String unit) {
        return response(streetResult(pid, number, route, city, stateLong, stateShort, countryLong,
                countryShort, zip, locationType, partial, resultType, lat, lon, unit));
    }

    private static String streetResult(String pid, String number, String route, String city,
                                       String stateLong, String stateShort, String countryLong, String countryShort,
                                       String zip, String locationType, boolean partial, String resultType,
                                       double lat, double lon, String unit) {
        List<String> components = new ArrayList<>();
        if (number != null) components.add(component(number, number, "street_number"));
        if (route != null) components.add(component(route, route, "route"));
        if (city != null) components.add(component(city, city, "locality"));
        if (stateLong != null && stateShort != null) {
            components.add(component(stateLong, stateShort, "administrative_area_level_1"));
        }
        if (countryLong != null && countryShort != null) components.add(component(countryLong, countryShort, "country"));
        if (zip != null) components.add(component(zip, zip, "postal_code"));
        if (unit != null) components.add(component(unit, unit, "subpremise"));
        String formatted = (number == null ? "" : number + " ") + (route == null ? "" : route)
                + (city == null ? "" : ", " + city)
                + (stateShort == null ? "" : ", " + stateShort)
                + (zip == null ? "" : " " + zip)
                + (countryLong == null ? "" : ", " + countryLong);
        return "{\"place_id\":\"" + pid + "\",\"partial_match\":" + partial
                + ",\"formatted_address\":\"" + formatted + "\",\"types\":[\"" + resultType + "\"],"
                + "\"address_components\":[" + String.join(",", components) + "],"
                + "\"geometry\":{\"location_type\":\"" + locationType + "\",\"location\":{\"lat\":"
                + lat + ",\"lng\":" + lon + "}}}";
    }

    private static String component(String longName, String shortName, String type) {
        return "{\"long_name\":\"" + longName + "\",\"short_name\":\"" + shortName
                + "\",\"types\":[\"" + type + "\"]}";
    }

    private static String response(String... results) {
        return "{\"status\":\"OK\",\"results\":[" + String.join(",", results) + "]}";
    }

    private static String zeroResults() {
        return "{\"status\":\"ZERO_RESULTS\",\"results\":[]}";
    }

    private static Map<String, String> queryParameters(String rawQuery) {
        java.util.HashMap<String, String> values = new java.util.HashMap<>();
        for (String part : rawQuery.split("&")) {
            int separator = part.indexOf('=');
            if (separator < 0) continue;
            String key = URLDecoder.decode(part.substring(0, separator), StandardCharsets.UTF_8);
            String value = URLDecoder.decode(part.substring(separator + 1), StandardCharsets.UTF_8);
            values.put(key, value);
        }
        return Map.copyOf(values);
    }

    private static final class Fixture implements AutoCloseable {
        private final HttpServer server;
        private final String ordinaryResponse;
        private final String discoveryResponse;
        private final String reverseResponse;
        private final List<Map<String, String>> requests = new CopyOnWriteArrayList<>();

        private Fixture(String ordinaryResponse, String discoveryResponse, String reverseResponse) throws Exception {
            this.ordinaryResponse = ordinaryResponse;
            this.discoveryResponse = discoveryResponse;
            this.reverseResponse = reverseResponse;
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/geocode", exchange -> {
                Map<String, String> request = queryParameters(exchange.getRequestURI().getRawQuery());
                requests.add(request);
                String body = request.containsKey("latlng") ? this.reverseResponse
                        : isDiscoveryRequest(request)
                        ? this.discoveryResponse : this.ordinaryResponse;
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                try (var output = exchange.getResponseBody()) {
                    output.write(bytes);
                }
            });
            server.start();
        }

        private PlaceCandidate resolve(PlaceCandidate candidate) {
            GeocodingClient client = new GeocodingClient("fixture-key",
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/geocode", "us", 1000, 2000, 2, 4, 0);
            return client.batchGeocode("owner", List.of(candidate)).getFirst();
        }

        private List<Map<String, String>> requests() {
            return List.copyOf(requests);
        }

        private List<Map<String, String>> forwardRequests() {
            return requests.stream().filter(request -> !request.containsKey("latlng")).toList();
        }

        private List<Map<String, String>> reverseRequests() {
            return requests.stream().filter(request -> request.containsKey("latlng")).toList();
        }

        private List<Map<String, String>> discoveryRequests() {
            return requests.stream().filter(Fixture::isDiscoveryRequest).toList();
        }

        private static boolean isDiscoveryRequest(Map<String, String> request) {
            return DISCOVERY_ADDRESS.equals(request.get("address"))
                    && DISCOVERY_COMPONENTS.equals(request.get("components"));
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
