# DASTA EDIFACT Compare for Java

Which delivery is short when the supplier confirms 36 pieces and the buyer ordered 36?
This small Java 17 library compares **one ORDERS and one ORDRSP** in a restricted
UN/EDIFACT D.96A profile. It matches line numbers within the same order, including
when the same article occurs twice. It has no runtime dependencies.

[English exercise](https://www.dasta-gmbh.de/en/insights/edifact-compare/#edifact-compare-java) ·
[Deutsche Übung](https://www.dasta-gmbh.de/wissen/edifact-compare/#edifact-compare-java)

## Try the test

From the repository root with JDK 17+ and Maven 3.9, run `mvn test`. The first run
downloads Maven plugins and JUnit. The library itself works in memory.
The fixtures are synthetic [orders.edi](src/test/resources/orders.edi) and
[ordrsp.edi](src/test/resources/ordrsp.edi). The response starts with line 30.

| Line | Article | Due | Ordered | Confirmed |
| --- | --- | --- | ---: | ---: |
| 10 | A-100 | 15 Jan | 12 | 9 |
| 30 | A-100 | 16 Jan | 24 | 27 |

Three extra pieces on 16 January cannot cover a shortage on 15 January.
For an integration test, pass your actual response text in place of the second file.
Assert both values and line numbers. Counting findings alone would miss swapped quantities.

```java
import de.dasta.edifact.EdifactCompare;
import de.dasta.edifact.EdifactCompare.Difference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import static de.dasta.edifact.EdifactCompare.Kind.QUANTITY;
import static org.junit.jupiter.api.Assertions.assertEquals;

class DeliveryTest {
    @Test void splitDelivery() throws Exception {
        var path = Path.of("src/test/resources");
        var order = Files.readString(path.resolve("orders.edi"));
        var response = Files.readString(path.resolve("ordrsp.edi"));
        assertEquals(List.of(
            new Difference(10, QUANTITY, "12", "9"),
            new Difference(30, QUANTITY, "24", "27")
        ), EdifactCompare.compare(order, response));
    }
}
```

## Use in a Maven project

Run `mvn clean install` in this checkout to install the library in your local Maven
repository. Add the dependency below to the consuming project's test dependencies.
JUnit 5 is only needed to run the example. Maven can resolve the dependency from
Central once that version is published there.

```xml
<dependency>
  <groupId>de.dasta-gmbh</groupId>
  <artifactId>edifact-compare</artifactId>
  <version>0.1.0</version>
  <scope>test</scope>
</dependency>
```

## Contract and limits

- Each input is one ASCII message up to 1 MiB. Use the delimiters in the fixtures.
  A single LF or CRLF is optional after each apostrophe. No UNA, UNB, escapes or BOM.
- UNH has a reference (1–14 letters, digits or hyphens) and ORDERS:D:96A:UN or
  ORDRSP:D:96A:UN. BGM requires 220 and function 9 for an order, 231 and 4 or 29
  for a response. Both require DTM 137 with a real YYYYMMDD date and format 102.
  The response must have exactly one RFF+ON matching the original order number.
  Document and article IDs allow 1–35 ASCII letters, digits, periods, underscores,
  slashes or hyphens. Status codes and header dates are parsed but not compared.
- Each of 1–5,000 lines needs LIN, QTY and a delivery DTM in this sequence.
  Unique LIN numbers are 1–999999 without leading zeros. LIN status is empty on
  orders and 3 or 5 on responses. Identify articles by code and scheme. Quantity
  qualifiers are 21 and 113 respectively, with a nonnegative decimal of up to
  15 digits, point or comma. Unit and scheme use 1–3 uppercase letters or digits.
  Date qualifiers are 2 and 69 respectively, both with format 102.
- End with UNS+S, CNT+2 with the line count and UNT with the segment count
  including UNH and UNT, plus the original message reference. Use the shortest
  decimal representation of both counts. Unsupported input or an ambiguous
  reference throws `IllegalArgumentException`. No partial comparison is returned.
- Findings follow order sequence, then additional lines in response sequence.
  OPEN means the response omits the line. It may still be confirmed later.
  ADDITIONAL means only the response includes that number. Renumbering can
  produce both. ARTICLE stops comparison for that line. UNIT suppresses QUANTITY.
  Dates are compared separately for the same article. No currency, party,
  stock, unit conversion, status consistency or complete EDIFACT validation.
  An empty result only concerns these compared fields. Never approve an order
  solely on this result. Avoid logging commercially sensitive values.

## Auf Deutsch

Mit `mvn test` prüfen Sie die zwei Dateien unter `src/test/resources`. Für A-100
fehlen am 15. Januar drei Stück. Am Folgetag sind drei zusätzliche Stück bestätigt.
Die Summe bleibt 36. Die Reihenfolge der Bestellantwort spielt für die Zuordnung
keine Rolle. Eine unbeantwortete Position bleibt offen. Das Profil ist enger als
das der VS-Code-Erweiterung. Insbesondere fehlen Umschläge, Partnersegmente und
abweichende Trennzeichen. Der Vergleich ersetzt keine Bestellfreigabe.

Apache-2.0 · [License](LICENSE)
