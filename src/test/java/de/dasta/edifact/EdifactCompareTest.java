package de.dasta.edifact;

import de.dasta.edifact.EdifactCompare.Difference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static de.dasta.edifact.EdifactCompare.Kind.*;
import static de.dasta.edifact.EdifactCompare.compare;
import static org.junit.jupiter.api.Assertions.*;

class EdifactCompareTest {
    private final String order;
    private final String response;

    EdifactCompareTest() throws IOException {
        var fixtures = Path.of("src/test/resources");
        order = Files.readString(fixtures.resolve("orders.edi"));
        response = Files.readString(fixtures.resolve("ordrsp.edi"));
    }

    @Test void splitDelivery() {
        assertEquals(List.of(
                new Difference(10, QUANTITY, "12", "9"),
                new Difference(30, QUANTITY, "24", "27")
        ), compare(order, response));
    }

    @Test void exchangedQuantitiesDoNotCancel() {
        String swapped = response.replace(":27:", ":12:").replace(":9:", ":24:");
        assertEquals(List.of(new Difference(10, QUANTITY, "12", "24"),
                new Difference(30, QUANTITY, "24", "12")), compare(order, swapped));
    }

    @Test void matchesReorderedLinesAndDecimalVariants() {
        String accepted = response.replace("RE-36+4", "RE-36+29").replace("+3+A-", "+5+A-")
                .replace(":27:", ":24.00:").replace(":9:", ":12,0:");
        assertTrue(compare(order.replace("\n", ""), accepted.replace("\n", "\r\n")).isEmpty());
    }

    @Test void missingResponseLineStaysOpen() {
        String partial = response.substring(0, response.indexOf("LIN+30")) +
                response.substring(response.indexOf("LIN+10")).replace("CNT+2:2", "CNT+2:1")
                        .replace("UNT+13", "UNT+10");
        assertEquals(List.of(new Difference(10, QUANTITY, "12", "9"),
                new Difference(30, OPEN, "A-100:SA", "")), compare(order, partial));
    }

    @Test void neverMatchOnItemAlone() {
        var result = compare(order, response.replace("LIN+30", "LIN+40"));
        assertEquals(List.of(new Difference(10, QUANTITY, "12", "9"),
                new Difference(30, OPEN, "A-100:SA", ""),
                new Difference(40, ADDITIONAL, "", "A-100:SA")), result);
    }

    @Test void suppressIncomparableQuantities() {
        var result = compare(order, response.replace("9:PCE", "9:KGM")
                .replace("30+3+A-100:SA", "30+3+B-200:SA").replace("20270115", "20270117"));
        assertEquals(List.of(new Difference(10, UNIT, "PCE", "KGM"),
                new Difference(10, DELIVERY_DATE, "2027-01-15", "2027-01-17"),
                new Difference(30, ARTICLE, "A-100:SA", "B-200:SA")), result);
        assertThrows(UnsupportedOperationException.class, result::clear);
    }

    @ParameterizedTest
    @CsvSource({"PO-42,PO-43", "ON:PO,ZZ:PO", "LIN+10,LIN+30", "LIN+10,LIN+",
            "LIN+10,LIN+01", "LIN+10,LIN+0", "LIN+10,LIN+1000000", "10+3+A,10+7+A",
            "RE-36+4,RE-36+27", "20270116,20270229", "20270108,00000101", "69:2027,2:2027",
            "CNT+2:2,CNT+2:3", "UNT+13,UNT+12", "13+2,13+1", "D:96A,D:01B",
            "QTY+113,QTY+21", "9:PCE,-1:PCE", "9:PCE,1E3:PCE", "9:PCE,1234567890123456:PCE",
            "9:PCE,12.34567890123456:PCE", "9:PCE,9:", "A-100,A?+100", "A-100,Aä",
            "A-100,A 100", "ORDRSP,ORDERS", "UNS+S,UNS+D", "137:,137:+"})
    void rejectsUnsupportedResponse(String from, String to) {
        String changed = response.replace(from, to);
        assertNotEquals(response, changed);
        assertThrows(IllegalArgumentException.class, () -> compare(order, changed));
    }

    @Test void rejectsMissingAndDuplicateReferenceEvenWithCorrectCount() {
        String ref = "RFF+ON:PO-42'\n";
        String missing = response.replace(ref, "").replace("UNT+13", "UNT+12");
        String twice = response.replace(ref, ref + ref).replace("UNT+13", "UNT+14");
        assertThrows(IllegalArgumentException.class, () -> compare(order, missing));
        assertThrows(IllegalArgumentException.class, () -> compare(order, twice));
    }

    @ParameterizedTest
    @CsvSource({"LIN+10,LIN+30", "LIN+30,LIN+", "QTY+21,QTY+113", "10++,10+3+", "PO-42,PO-99"})
    void rejectsAmbiguousOrder(String from, String to) {
        assertThrows(IllegalArgumentException.class, () -> compare(order.replace(from, to), response));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"UNA:+.? '", "UNB+UNOC:3'", " '", "junk"})
    void rejectsEmptyOrUnsupported(String value) {
        assertThrows(IllegalArgumentException.class, () -> compare(value, response));
        assertThrows(IllegalArgumentException.class, () -> compare(order, value));
        assertThrows(IllegalArgumentException.class, () -> compare(order, value + "X" + response));
    }

    @Test void rejectsTruncatedOversizedAndConcatenatedInput() {
        assertThrows(IllegalArgumentException.class, () -> compare(order, response.strip().substring(0,
                response.strip().length() - 1)));
        assertThrows(IllegalArgumentException.class, () -> compare("x".repeat(1_048_577), response));
        assertThrows(IllegalArgumentException.class, () -> compare(order, response + response));
        assertThrows(IllegalArgumentException.class, () -> compare(order, "UNA:+.? '\n" + response));
    }
}
