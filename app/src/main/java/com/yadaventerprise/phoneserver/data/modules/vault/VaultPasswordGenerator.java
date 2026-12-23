package com.yadaventerprise.phoneserver.data.modules.vault;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Cryptographically strong, configurable password generator (no weak PRNG). */
public final class VaultPasswordGenerator {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 64;
    private static final String LOWER = "abcdefghijkmnopqrstuvwxyz";
    private static final String UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final String DIGITS = "23456789";
    private static final String SYMBOLS = "!@#$%^&*()-_=+[]{}?";
    private static final SecureRandom RANDOM = new SecureRandom();

    private VaultPasswordGenerator() {
    }

    public static String generate(int requestedLength, boolean includeSymbols) {
        int length = Math.max(MIN_LENGTH, Math.min(MAX_LENGTH, requestedLength));
        String symbolSet = includeSymbols ? SYMBOLS : "";
        String all = LOWER + UPPER + DIGITS + symbolSet;
        List<Character> chars = new ArrayList<>(length);
        chars.add(pick(LOWER));
        chars.add(pick(UPPER));
        chars.add(pick(DIGITS));
        if (includeSymbols) chars.add(pick(symbolSet));
        while (chars.size() < length) chars.add(pick(all));
        Collections.shuffle(chars, RANDOM);
        StringBuilder out = new StringBuilder(length);
        for (char c : chars) out.append(c);
        return out.toString();
    }

    private static char pick(String alphabet) {
        return alphabet.charAt(RANDOM.nextInt(alphabet.length()));
    }
}
