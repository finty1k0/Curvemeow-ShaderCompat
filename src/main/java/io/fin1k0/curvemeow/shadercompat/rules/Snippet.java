package io.fin1k0.curvemeow.shadercompat.rules;

import java.util.*;
import java.util.regex.*;

/** Returns spans in the original source. Text outside a matched span is never reserialized. */
final class Snippet {
    record Span(int start, int end, String text) {}

    private record Token(int start, int end, String text) {}

    private static final Pattern IDENT = Pattern.compile("[A-Za-z_][A-Za-z_0-9]*");
    private static final Pattern CAPTURE = Pattern.compile("\\$[A-Za-z_][A-Za-z_0-9]*");
    private static final Pattern TOKEN =
            Pattern.compile(
                    "\\s++|//[^\\r\\n]*+|/\\*[\\s\\S]*?(?:\\*/|\\z)|\"(?:[^\"\\\\]++|\\\\.)*+\""
                            + "|\\$?[A-Za-z_][A-Za-z_0-9]*|0[xX][a-fA-F0-9]+[uU]?"
                            + "|(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?(?:[lL]?[fF]|[uU])?"
                            + "|<<=|>>=|\\+\\+|--|&&|\\|\\||\\^\\^|<<|>>|[+*/%<>=!&|^-]=|.");
    private final String find, replace;
    private final List<Token> pattern;

    Snippet(String mode, String find, String replace) {
        this.find = find;
        this.replace = replace;
        if (find.isBlank()) throw new IllegalArgumentException("Empty find");
        if (mode.equals("literal")) {
            pattern = null;
        } else if (mode.equals("tokens")) {
            pattern = lex(find);
            if (pattern.isEmpty()) throw new IllegalArgumentException("Token pattern needs code");
            var refs = CAPTURE.matcher(replace);
            while (refs.find()) {
                if (pattern.stream().noneMatch(t -> t.text.equals(refs.group())))
                    throw new IllegalArgumentException("Unbound capture " + refs.group());
            }
        } else throw new IllegalArgumentException("Unknown mode " + mode);
    }

    private static List<Token> lex(String text) {
        var tokens = new ArrayList<Token>();
        Matcher m = TOKEN.matcher(text);
        while (m.find()) {
            String word = m.group();
            if (Character.isWhitespace(word.charAt(0))
                    || word.startsWith("//")
                    || word.startsWith("/*")) continue;
            tokens.add(new Token(m.start(), m.end(), word));
        }
        return tokens;
    }

    List<Span> matches(String text, int expected) {
        var spans = new ArrayList<Span>();
        if (pattern == null) {
            for (int i = text.indexOf(find);
                    i >= 0 && spans.size() <= expected;
                    i = text.indexOf(find, i + find.length()))
                spans.add(new Span(i, i + find.length(), replace));
            return spans;
        }
        var tokens = lex(text);
        Map<String, String> bindings = new HashMap<>();
        outer:
        for (int i = 0; i + pattern.size() <= tokens.size() && spans.size() <= expected; i++) {
            bindings.clear();
            for (int k = 0; k < pattern.size(); k++) {
                String key = pattern.get(k).text;
                String word = tokens.get(i + k).text;
                if (key.startsWith("$")) {
                    if (!IDENT.matcher(word).matches()) continue outer;
                    String bound = bindings.putIfAbsent(key, word);
                    if (bound != null && !bound.equals(word)) continue outer;
                } else if (!word.equals(key)) continue outer;
            }
            String out =
                    bindings.isEmpty()
                            ? replace
                            : CAPTURE.matcher(replace)
                                    .replaceAll(
                                            m -> Matcher.quoteReplacement(bindings.get(m.group())));
            spans.add(new Span(tokens.get(i).start, tokens.get(i + pattern.size() - 1).end, out));
            i += pattern.size() - 1;
        }
        return spans;
    }
}
