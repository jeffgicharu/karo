package com.jeffgicharu.karo.notify.messages;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The wording of every message, in English and Kiswahili, from {@code sms/<language>.properties}. Placeholders
 * look like {@code {student}}. Both files must define the same messages, checked at start-up, so a missing
 * translation is found before a family gets a blank message.
 */
public class SmsTemplates {

    public static final Set<String> LANGUAGES = Set.of("en", "sw");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-z]+)}");

    private final Map<String, Properties> byLanguage;

    public SmsTemplates() {
        this.byLanguage = Map.of("en", load("en"), "sw", load("sw"));
        if (!byLanguage
                .get("en")
                .stringPropertyNames()
                .equals(byLanguage.get("sw").stringPropertyNames())) {
            throw new IllegalStateException("sms/en.properties and sms/sw.properties define different messages");
        }
    }

    /** The message in the guardian's language, English if that language is not offered. */
    public String render(String language, String key, Map<String, String> values) {
        Properties texts = byLanguage.getOrDefault(language, byLanguage.get("en"));
        String template = texts.getProperty(key);
        if (template == null) {
            throw new IllegalArgumentException("No message " + key);
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String value = values.get(matcher.group(1));
            if (value == null) {
                throw new IllegalArgumentException("Message " + key + " needs a value for {" + matcher.group(1) + "}");
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        return matcher.appendTail(out).toString();
    }

    private static Properties load(String language) {
        String path = "sms/" + language + ".properties";
        try (InputStream in = SmsTemplates.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing " + path);
            }
            Properties texts = new Properties();
            texts.load(new InputStreamReader(in, UTF_8));
            return texts;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
