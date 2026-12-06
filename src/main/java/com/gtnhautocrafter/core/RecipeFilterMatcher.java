package com.gtnhautocrafter.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * GTNH NEI-style recipe search query parser and matcher.
 *
 * <p>Supported syntax (all case-insensitive):
 * <ul>
 *   <li>{@code iron plate} — AND: matches recipes containing both "iron" and "plate" in inputs, outputs, category, or ID</li>
 *   <li>{@code copper | tin} — OR: matches recipes matching either side</li>
 *   <li>{@code -dust} — NOT: excludes recipes matching "dust"</li>
 *   <li>{@code "iron rod"} — quoted phrase with spaces</li>
 *   <li>{@code >rod} or {@code out:rod} — matches output item names only</li>
 *   <li>{@code <oxygen} or {@code in:oxygen} — matches input/catalyst item names only</li>
 *   <li>{@code @gtceu} — matches mod namespace of recipe ID or items</li>
 *   <li>{@code $wiremill} or {@code cat:wiremill} — matches recipe category / machine name</li>
 * </ul>
 */
public final class RecipeFilterMatcher {

    public record RecipeSearchEntry(
            List<String> inputNames,
            List<String> outputNames,
            List<String> modIds,
            String categoryName,
            String recipeId) {

        public static RecipeSearchEntry of(
                List<String> inputNames,
                List<String> outputNames,
                List<String> modIds,
                String categoryName,
                String recipeId) {
            return new RecipeSearchEntry(
                    toLowerList(inputNames),
                    toLowerList(outputNames),
                    toLowerList(modIds),
                    categoryName == null ? "" : categoryName.toLowerCase(Locale.ROOT),
                    recipeId == null ? "" : recipeId.toLowerCase(Locale.ROOT)
            );
        }

        private static List<String> toLowerList(List<String> raw) {
            if (raw == null || raw.isEmpty()) {
                return List.of();
            }
            List<String> out = new ArrayList<>(raw.size());
            for (String s : raw) {
                if (s != null && !s.isEmpty()) {
                    out.add(s.toLowerCase(Locale.ROOT));
                }
            }
            return out;
        }
    }

    private enum Scope {
        ANY,
        OUTPUT,
        INPUT,
        MOD,
        CATEGORY
    }

    private record Term(Scope scope, String value, boolean negated) {
        boolean matches(RecipeSearchEntry entry) {
            boolean rawMatch = switch (scope) {
                case OUTPUT -> containsAny(entry.outputNames(), value);
                case INPUT -> containsAny(entry.inputNames(), value);
                case MOD -> containsAny(entry.modIds(), value) || entry.recipeId().startsWith(value + ":");
                case CATEGORY -> entry.categoryName().contains(value);
                case ANY -> containsAny(entry.outputNames(), value)
                        || containsAny(entry.inputNames(), value)
                        || entry.categoryName().contains(value)
                        || entry.recipeId().contains(value);
            };
            return negated ? !rawMatch : rawMatch;
        }

        private static boolean containsAny(List<String> list, String needle) {
            for (String item : list) {
                if (item.contains(needle)) {
                    return true;
                }
            }
            return false;
        }
    }

    private final List<List<Term>> orClauses;

    private RecipeFilterMatcher(List<List<Term>> orClauses) {
        this.orClauses = orClauses;
    }

    public boolean isEmpty() {
        return orClauses.isEmpty();
    }

    public boolean matches(RecipeSearchEntry entry) {
        if (orClauses.isEmpty()) {
            return true;
        }
        if (entry == null) {
            return false;
        }
        for (List<Term> andTerms : orClauses) {
            boolean allMatched = true;
            for (Term term : andTerms) {
                if (!term.matches(entry)) {
                    allMatched = false;
                    break;
                }
            }
            if (allMatched) {
                return true;
            }
        }
        return false;
    }

    public static RecipeFilterMatcher compile(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return new RecipeFilterMatcher(List.of());
        }

        List<String> rawClauses = splitByPipeOutsideQuotes(rawQuery);
        List<List<Term>> compiledClauses = new ArrayList<>();

        for (String clause : rawClauses) {
            List<String> tokens = tokenizeRespectingQuotes(clause);
            List<Term> terms = new ArrayList<>();
            for (String token : tokens) {
                Term parsed = parseToken(token);
                if (parsed != null) {
                    terms.add(parsed);
                }
            }
            if (!terms.isEmpty()) {
                compiledClauses.add(terms);
            }
        }

        return new RecipeFilterMatcher(compiledClauses);
    }

    private static Term parseToken(String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }

        boolean negated = false;
        int start = 0;
        if (token.charAt(0) == '-' && token.length() > 1) {
            negated = true;
            start = 1;
        }

        String rest = token.substring(start);
        if (rest.isEmpty()) {
            return null;
        }

        Scope scope = Scope.ANY;
        String value = rest;

        if (rest.startsWith(">")) {
            scope = Scope.OUTPUT;
            value = rest.substring(1);
        } else if (rest.startsWith("<")) {
            scope = Scope.INPUT;
            value = rest.substring(1);
        } else if (rest.startsWith("@")) {
            scope = Scope.MOD;
            value = rest.substring(1);
        } else if (rest.startsWith("$")) {
            scope = Scope.CATEGORY;
            value = rest.substring(1);
        } else if (rest.regionMatches(true, 0, "out:", 0, 4)) {
            scope = Scope.OUTPUT;
            value = rest.substring(4);
        } else if (rest.regionMatches(true, 0, "in:", 0, 3)) {
            scope = Scope.INPUT;
            value = rest.substring(3);
        } else if (rest.regionMatches(true, 0, "cat:", 0, 4)) {
            scope = Scope.CATEGORY;
            value = rest.substring(4);
        }

        value = stripQuotes(value).trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) {
            return null;
        }

        return new Term(scope, value, negated);
    }

    private static List<String> splitByPipeOutsideQuotes(String input) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
                current.append(c);
            } else if (c == '|' && !inQuotes) {
                parts.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        parts.add(current.toString());
        return parts;
    }

    private static List<String> tokenizeRespectingQuotes(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
                current.append(c);
            } else if (Character.isWhitespace(c) && !inQuotes) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (current.length() > 0) {
            tokens.add(current.toString());
        }
        return tokens;
    }

    private static String stripQuotes(String s) {
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            return s.substring(1, s.length() - 1);
        }
        return s.replace("\"", "");
    }
}
