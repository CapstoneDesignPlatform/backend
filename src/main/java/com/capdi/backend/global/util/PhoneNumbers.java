package com.capdi.backend.global.util;

import java.util.Optional;
import java.util.regex.Pattern;

public final class PhoneNumbers {

	private static final Pattern MOBILE = Pattern.compile("^01[016789]\\d{7,8}$");

	private PhoneNumbers() {
	}

	/** Strips non-digits and returns the number only if it is a Korean mobile number. */
	public static Optional<String> normalize(String raw) {
		if (raw == null) {
			return Optional.empty();
		}
		String digits = raw.replaceAll("\\D", "");
		return MOBILE.matcher(digits).matches() ? Optional.of(digits) : Optional.empty();
	}

	/** Expects an already-normalized number (10 or 11 digits). */
	public static String mask(String normalized) {
		return normalized.substring(0, 3) + "****" + normalized.substring(normalized.length() - 4);
	}

	/** Expects a normalized number: 11 digits -> 3-4-4, 10 digits -> 3-3-4. */
	public static String format(String normalized) {
		int n = normalized.length();
		return normalized.substring(0, 3) + "-" + normalized.substring(3, n - 4) + "-" + normalized.substring(n - 4);
	}

	public static boolean sameNumber(String a, String b) {
		Optional<String> na = normalize(a);
		return na.isPresent() && na.equals(normalize(b));
	}
}
