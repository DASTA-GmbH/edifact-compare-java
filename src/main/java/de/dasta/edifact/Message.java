package de.dasta.edifact;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fail closed on anything outside the documented single-message test profile. */
record Message(String orderId, Map<Integer, Line> lines) {
    record Line(String article, BigDecimal quantity, String unit, LocalDate date) {}

    private static final String ID = "([A-Za-z0-9._/-]{1,35})";
    private static final Pattern ORDER = Pattern.compile("UNH[+]([A-Za-z0-9-]{1,14})[+]ORDERS:D:96A:UN");
    private static final Pattern RESPONSE = Pattern.compile("UNH[+]([A-Za-z0-9-]{1,14})[+]ORDRSP:D:96A:UN");
    private static final Pattern BUY = Pattern.compile("BGM[+]220[+]" + ID + "[+]9");
    private static final Pattern REPLY = Pattern.compile("BGM[+]231[+]" + ID + "[+](?:4|29)");
    private static final Pattern REFERENCE = Pattern.compile("RFF[+]ON:" + ID);
    private static final Pattern DOCUMENT = datePattern(137);
    private static final Pattern REQUESTED = datePattern(2);
    private static final Pattern CONFIRMED = datePattern(69);
    private static final Pattern ORDER_LINE = linePattern("");
    private static final Pattern RESPONSE_LINE = linePattern("[35]");
    private static final Pattern ORDER_QTY = quantityPattern(21);
    private static final Pattern RESPONSE_QTY = quantityPattern(113);

    private static Pattern datePattern(int code) {
        return Pattern.compile("DTM[+]" + code + ":([0-9]{8}):102");
    }

    private static Pattern linePattern(String status) {
        return Pattern.compile("LIN[+]([1-9][0-9]{0,5})[+]" + status + "[+]" + ID + ":([A-Z0-9]{1,3})");
    }

    private static Pattern quantityPattern(int qualifier) {
        return Pattern.compile("QTY[+]" + qualifier + ":([0-9]{1,15}(?:[.,][0-9]{1,14})?):([A-Z0-9]{1,3})");
    }

    static Message parse(String input, boolean response) {
        var cursor = new Cursor(input);
        String ref = cursor.take(response ? RESPONSE : ORDER).group(1);
        String orderId = cursor.take(response ? REPLY : BUY).group(1);
        cursor.date(DOCUMENT);
        if (response) {
            orderId = cursor.take(REFERENCE).group(1);
        }
        var lines = new LinkedHashMap<Integer, Line>();
        do {
            var lin = cursor.take(response ? RESPONSE_LINE : ORDER_LINE);
            int number = Integer.parseInt(lin.group(1));
            if (lines.containsKey(number) || lines.size() >= 5000) {
                throw cursor.invalid();
            }
            var qty = cursor.take(response ? RESPONSE_QTY : ORDER_QTY);
            String value = qty.group(1).replace(',', '.');
            if (value.replace(".", "").length() > 15) {
                throw cursor.invalid();
            }
            var date = cursor.date(response ? CONFIRMED : REQUESTED);
            lines.put(number, new Line(lin.group(2) + ":" + lin.group(3),
                    new BigDecimal(value), qty.group(2), date));
        } while (cursor.input.startsWith("LIN+", cursor.offset));
        cursor.expect("UNS+S");
        cursor.expect("CNT+2:" + lines.size());
        cursor.expect("UNT+" + (cursor.index + 1) + "+" + ref);
        if (cursor.offset != input.length()) {
            throw cursor.invalid();
        }
        return new Message(orderId, lines);
    }

    private static final class Cursor {
        private final String input;
        private int offset;
        private int index;

        Cursor(String input) {
            if (input == null || input.length() > 1_048_576) {
                throw new IllegalArgumentException("Expected one message of at most 1 MiB ASCII");
            }
            this.input = input;
        }

        IllegalArgumentException invalid() {
            return new IllegalArgumentException("Unsupported or invalid segment " + index);
        }

        private String next() {
            index++;
            int end = input.indexOf('\'', offset);
            if (end < 0 || end - offset > 128) {
                throw invalid();
            }
            String segment = input.substring(offset, end);
            offset = end + 1;
            if (input.startsWith("\r\n", offset)) {
                offset += 2;
            } else if (input.startsWith("\n", offset)) {
                offset++;
            }
            return segment;
        }

        Matcher take(Pattern pattern) {
            Matcher match = pattern.matcher(next());
            if (!match.matches()) {
                throw invalid();
            }
            return match;
        }

        void expect(String segment) {
            if (!next().equals(segment)) {
                throw invalid();
            }
        }

        LocalDate date(Pattern pattern) {
            String text = take(pattern).group(1);
            try {
                LocalDate result = LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE);
                if (result.getYear() == 0) {
                    throw invalid();
                }
                return result;
            } catch (DateTimeException ex) {
                throw invalid();
            }
        }
    }
}
