package quillwright.core;
public enum Overflow {
    /** Extra text goes on a new page, so every later page keeps its layout and shifts along. */
    NEW_PAGE,
    /** Extra text goes to the top of the next page, which pushes its own text on in turn. */
    NEXT_PAGE
}
