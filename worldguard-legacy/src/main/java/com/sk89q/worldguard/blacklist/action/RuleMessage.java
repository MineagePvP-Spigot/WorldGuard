package com.sk89q.worldguard.blacklist.action;

import java.util.IllegalFormatException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Formats the item token in custom blacklist messages. */
final class RuleMessage {
    private static final Pattern TOKEN = Pattern.compile("%%|%(?:1\\$)?s");

    private RuleMessage() {
    }

    static String format(String text, String item) {
        try {
            // Preserve valid legacy Java format strings, including positional ones.
            return String.format(text, item);
        } catch (IllegalFormatException ignored) {
            // A literal percent or repeated %s should never interrupt the event.
            Matcher matcher = TOKEN.matcher(text);
            StringBuffer result = new StringBuffer();
            while (matcher.find()) {
                matcher.appendReplacement(result, "%%".equals(matcher.group()) ? "%" : Matcher.quoteReplacement(item));
            }
            matcher.appendTail(result);
            return result.toString();
        }
    }
}
