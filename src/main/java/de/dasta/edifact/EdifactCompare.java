package de.dasta.edifact;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Compares a pair of line-based D.96A test messages in memory.
 * See the project guide for the exact subset. No sender, price, or acceptance checks are made.
 */
public final class EdifactCompare {
    private EdifactCompare() {}

    /** Field or presence of a line that differs between the two messages. */
    public enum Kind {
        /** Ordered line absent from the response. This does not imply rejection. */
        OPEN,
        /** Response line without an order line of that number. */
        ADDITIONAL,
        /** Product identifier or identification scheme differs. */
        ARTICLE,
        /** Units differ. No quantity conversion is attempted. */
        UNIT,
        /** Quantities differ for the same article and unit. */
        QUANTITY,
        /** Requested and confirmed dates differ. */
        DELIVERY_DATE
    }

    /**
     * A single difference. Article values include the identification scheme, dates are ISO dates.
     * @param line original LIN number in the message
     * @param kind category of change
     * @param ordered order value, empty for an additional line
     * @param confirmed response value, empty for an open line
     */
    public record Difference(int line, Kind kind, String ordered, String confirmed) {}

    /**
     * Matches lines by LIN number after checking the response's RFF+ON order reference.
     * Different articles stop further field comparison for that line.
     * Document and line status codes are limited by the profile and are not compared.
     * @param order one ORDERS message, without interchange envelope
     * @param response one ORDRSP message, without interchange envelope
     * @return immutable differences in order sequence, followed by additional response lines
     * @throws IllegalArgumentException for malformed, ambiguous or unsupported input
     */
    public static List<Difference> compare(String order, String response) {
        var request = Message.parse(order, false);
        var reply = Message.parse(response, true);
        if (!Objects.equals(request.orderId(), reply.orderId())) {
            throw new IllegalArgumentException("ORDRSP reference does not match the order");
        }
        var result = new ArrayList<Difference>();
        request.lines().forEach((number, a) -> {
            var b = reply.lines().get(number);
            if (b == null) {
                result.add(new Difference(number, Kind.OPEN, a.article(), ""));
            } else if (!a.article().equals(b.article())) {
                result.add(new Difference(number, Kind.ARTICLE, a.article(), b.article()));
            } else {
                if (!a.unit().equals(b.unit())) {
                    result.add(new Difference(number, Kind.UNIT, a.unit(), b.unit()));
                } else if (a.quantity().compareTo(b.quantity()) != 0) {
                    result.add(new Difference(number, Kind.QUANTITY,
                            a.quantity().toPlainString(), b.quantity().toPlainString()));
                }
                if (!a.date().equals(b.date())) {
                    result.add(new Difference(number, Kind.DELIVERY_DATE,
                            a.date().toString(), b.date().toString()));
                }
            }
        });
        reply.lines().forEach((number, b) -> {
            if (!request.lines().containsKey(number)) {
                result.add(new Difference(number, Kind.ADDITIONAL, "", b.article()));
            }
        });
        return List.copyOf(result);
    }
}
