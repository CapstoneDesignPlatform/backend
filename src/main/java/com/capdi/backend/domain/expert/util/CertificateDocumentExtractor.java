package com.capdi.backend.domain.expert.util;

import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Conservative, label-based certificate candidate extraction. It does not verify authenticity. */
@Component
public class CertificateDocumentExtractor {
    private static final Pattern LABEL = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}])(?:(?<name>자격증명|자격명|자격증|certificate\\s*(?:name|title))"
                    + "|(?<authority>발급기관|발행기관|발급처|issuer|issuing\\s*authority)"
                    + "|(?<issue>발급일|취득일|issue\\s*date)"
                    + "|(?<expiry>만료일|유효기간(?:\\s*종료일)?|expiry\\s*date|expiration\\s*date)"
                    + "|(?<number>자격번호|등록번호|인증번호|certificate\\s*(?:no|number)))"
                    + "(?=\\h|[:：]|$)\\h*[:：]?\\h*");
    private static final Pattern DATE = Pattern.compile("^(?:(\\d{4})[-./](\\d{1,2})[-./](\\d{1,2})"
            + "|(\\d{4})\\h*년\\h*(\\d{1,2})\\h*월\\h*(\\d{1,2})\\h*일|(\\d{4})(\\d{2})(\\d{2}))$");

    public Map<Field, Result> extract(String text) {
        Map<Field, List<Candidate>> candidates = new EnumMap<>(Field.class);
        for (Field field : Field.values()) candidates.put(field, new ArrayList<>());
        String[] lines = text == null ? new String[0] : text.split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            var matcher = LABEL.matcher(lines[i]);
            List<Marker> markers = new ArrayList<>();
            while (matcher.find()) {
                Field field = field(matcher);
                markers.add(new Marker(field, matcher.start(), matcher.end()));
            }
            for (int m = 0; m < markers.size(); m++) {
                Marker marker = markers.get(m);
                int end = m + 1 < markers.size() ? markers.get(m + 1).start() : lines[i].length();
                String raw = lines[i].substring(marker.valueStart(), end).strip();
                boolean unverifiedLine = false;
                if (raw.isEmpty() && i + 1 < lines.length && !lines[i + 1].isBlank()
                        && !LABEL.matcher(lines[i + 1]).find()) {
                    raw = lines[i + 1].strip();
                    unverifiedLine = true;
                }
                for (String part : raw.split("[;|]", -1)) {
                    String candidate = part.strip();
                    if (candidate.isEmpty()) continue;
                    Parsed parsed = parse(marker.field(), candidate);
                    candidates.get(marker.field()).add(new Candidate(parsed.value(), candidate, parsed.valid(),
                            unverifiedLine ? "UNVERIFIED_NEXT_LINE_ASSOCIATION" : parsed.reason(), i + 1,
                            lines[i].strip()));
                }
            }
        }
        Map<Field, Result> result = new EnumMap<>(Field.class);
        for (Field field : Field.values()) result.put(field, summarize(candidates.get(field)));
        return Map.copyOf(result);
    }

    private Field field(java.util.regex.Matcher matcher) {
        if (matcher.group("name") != null) return Field.CERTIFICATE_NAME;
        if (matcher.group("authority") != null) return Field.ISSUING_AUTHORITY;
        if (matcher.group("issue") != null) return Field.ISSUE_DATE;
        if (matcher.group("expiry") != null) return Field.EXPIRY_DATE;
        return Field.CERTIFICATE_NUMBER;
    }

    private Parsed parse(Field field, String raw) {
        if (field == Field.ISSUE_DATE || field == Field.EXPIRY_DATE) {
            var matcher = DATE.matcher(raw.replaceAll("\\h*([-./])\\h*", "$1"));
            if (!matcher.matches()) return new Parsed(null, false, "INVALID_DATE");
            int offset = matcher.group(1) != null ? 1 : matcher.group(4) != null ? 4 : 7;
            try {
                int year = Integer.parseInt(matcher.group(offset));
                if (year < 1) return new Parsed(null, false, "INVALID_DATE");
                return new Parsed(LocalDate.of(year, Integer.parseInt(matcher.group(offset + 1)),
                        Integer.parseInt(matcher.group(offset + 2))).toString(), true, null);
            } catch (DateTimeException | NumberFormatException e) {
                return new Parsed(null, false, "INVALID_DATE");
            }
        }
        String normalized = raw.replaceAll("\\h+", " ").strip();
        boolean valid = normalized.length() <= 200 && normalized.codePoints().anyMatch(Character::isLetterOrDigit)
                && !normalized.matches(".*[?？�].*");
        return new Parsed(valid ? normalized : null, valid, valid ? null : "UNREADABLE_VALUE");
    }

    private Result summarize(List<Candidate> candidates) {
        List<String> values = candidates.stream().filter(Candidate::valid).map(Candidate::value).distinct().toList();
        boolean uncertain = candidates.stream().anyMatch(candidate -> !candidate.valid()
                || "UNVERIFIED_NEXT_LINE_ASSOCIATION".equals(candidate.reason()));
        State state = candidates.isEmpty() ? State.NOT_FOUND
                : values.size() == 1 && !uncertain ? State.VALUE_FOUND : State.AMBIGUOUS;
        return new Result(state, state == State.VALUE_FOUND ? values.get(0) : null, List.copyOf(candidates));
    }

    public enum Field { CERTIFICATE_NAME, ISSUING_AUTHORITY, ISSUE_DATE, EXPIRY_DATE, CERTIFICATE_NUMBER }
    public enum State { VALUE_FOUND, NOT_FOUND, AMBIGUOUS }
    public record Candidate(String value, String raw, boolean valid, String reason, int lineNumber, String evidence) { }
    public record Result(State state, String value, List<Candidate> candidates) { }
    private record Marker(Field field, int start, int valueStart) { }
    private record Parsed(String value, boolean valid, String reason) { }
}
