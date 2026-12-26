package quillwright.core;
/**
 * One page. Immutable, so an undo snapshot is just a copied list.
 * cont:  this page carries straight on from the page before it.
 * joint: whitespace taken out at that join (a space, or up to two newlines), so joining again loses nothing.
 * carry: repeated at the top of the page and not part of the running text: a divider the book has on every page,
 *        then formatting codes that were still active on the page before.
 */
public record Page(String text, boolean locked, boolean cont, String joint, String carry) {
    public static final Page BLANK = new Page("", false, false, "", "");
    public static Page of(String t) { return new Page(t, false, false, "", ""); }
    public Page withText(String t) { return new Page(t, locked, cont, joint, carry); }
    public Page withLocked(boolean l) { return new Page(text, l, l ? false : cont, l ? "" : joint, l ? "" : carry); }
    public Page detached() { return new Page(text, locked, false, "", ""); }
    /**
     * Length of what is repeated at the top of this page: a divider, formatting codes, or both. 0 if the writer removed it.
     * If only the codes after a divider were changed, the divider still counts.
     */
    int carryLen() { if (carry.isEmpty()) return 0; if (text.startsWith(carry)) return carry.length(); String d = divider(); return !d.isEmpty() && text.startsWith(d) ? d.length() : 0; }
    /** The divider part of what is repeated, without the formatting codes that may follow it. */
    String divider() { return carry.replaceFirst("(\u00a7.)+$", ""); }
    String body() { return text.substring(carryLen()); }
}
