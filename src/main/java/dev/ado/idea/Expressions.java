package dev.ado.idea;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Offsets are UTF-16 positions in the original YAML scalar, including YAML quotes. */
final class Expressions {
    enum Kind { DELIMITER, KEYWORD, FUNCTION, NAME, CONSTANT, STRING, VARIABLE, ERROR }
    record Token(int start, int end, Kind kind) {}
    private static final Set<String> KEYWORDS = Set.of("if", "elseif", "else", "each", "in", "insert");
    private static final Pattern MACRO = Pattern.compile("\\$\\([a-zA-Z_][a-zA-Z_0-9.\\-]*\\)");

    static List<Token> tokens(String source) {
        var result = new ArrayList<Token>();
        for (int pos = 0; (pos = source.indexOf('$', pos)) >= 0;) {
            boolean template = source.startsWith("${{", pos);
            if (template || source.startsWith("$[", pos)) {
                pos = expression(source, pos, template, result);
            } else if (source.startsWith("$(", pos)) {
                var macro = MACRO.matcher(source).region(pos, source.length());
                if (macro.lookingAt()) {
                    result.add(new Token(pos, macro.end(), Kind.VARIABLE));
                    pos = macro.end();
                } else pos++;
            } else pos++;
        }
        return result;
    }

    /** Raw condition: fields also accept functions without an expression wrapper. */
    static List<Token> condition(String source) {
        var embedded = tokens(source);
        var result = new ArrayList<>(embedded);
        var word = Pattern.compile("[A-Za-z_][A-Za-z_0-9]*").matcher(source);
        while (word.find()) {
            int start = word.start(), next = word.end();
            while (next < source.length() && Character.isWhitespace(source.charAt(next))) next++;
            if (next < source.length() && source.charAt(next) == '(' && embedded.stream().noneMatch(t -> t.start() <= start && start < t.end()))
                result.add(new Token(start, word.end(), Kind.FUNCTION));
        }
        return result;
    }

    private static int expression(String s, int start, boolean template, List<Token> result) {
        int i = start + (template ? 3 : 2);
        int opener = result.size();
        result.add(new Token(start, i, Kind.DELIMITER));
        int brackets = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (template ? s.startsWith("}}", i) : c == ']' && brackets == 0) {
                int end = i + (template ? 2 : 1);
                result.add(new Token(i, end, Kind.DELIMITER));
                return end;
            }
            int from = i++;
            if (c == '\'' || c == '"') {
                while (i < s.length()) {
                    if (s.charAt(i++) == c) {
                        if (i >= s.length() || s.charAt(i) != c) break;
                        i++;
                    }
                }
                result.add(new Token(from, i, Kind.STRING));
            } else if (Character.isLetterOrDigit(c) || c == '_') {
                while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) i++;
                String word = s.substring(from, i).toLowerCase(Locale.ROOT);
                int next = i;
                while (next < s.length() && Character.isWhitespace(s.charAt(next))) next++;
                Kind kind = Kind.NAME;
                if (next < s.length() && s.charAt(next) == '(') kind = Kind.FUNCTION;
                else if (KEYWORDS.contains(word)) kind = Kind.KEYWORD;
                else if (word.equals("true") || word.equals("false") || Character.isDigit(c)) kind = Kind.CONSTANT;
                result.add(new Token(from, i, kind));
            } else if (c == '[') brackets++;
            else if (c == ']' && brackets > 0) brackets--;
        }
        result.set(opener, new Token(start, start + (template ? 3 : 2), Kind.ERROR));
        return i;
    }
}
