import java.util.ArrayList;
import java.util.List;

private static List<String> parse(String input) {
    List<String> tokens = new ArrayList<>();
    StringBuilder current = new StringBuilder();

    boolean inSingle = false;
    boolean inDouble = false;

    for (int i = 0; i < input.length(); i++) {
        char c = input.charAt(i);

        // ENTER/EXIT SINGLE QUOTES (only if NOT inside double quotes)
        if (c == '\'' && !inDouble) {
            inSingle = !inSingle;
            continue;
        }

        // ENTER/EXIT DOUBLE QUOTES (only if NOT inside single quotes)
        if (c == '\"' && !inSingle) {
            inDouble = !inDouble;
            continue;
        }

        // WHITESPACE HANDLING (only outside both quotes)
        if (!inSingle && !inDouble && Character.isWhitespace(c)) {
            if (current.length() > 0) {
                tokens.add(current.toString());
                current.setLength(0);
            }
            continue;
        }

        // NORMAL CHARACTER (inside any mode)
        current.append(c);
    }

    // flush last token
    if (current.length() > 0) {
        tokens.add(current.toString());
    }

    return tokens;
}
