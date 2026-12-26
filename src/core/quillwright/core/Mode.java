package quillwright.core;
public enum Mode {
    /** Text re-flows across linked pages as you type. */
    AUTO,
    /** Pages may run over; nothing moves until you press the push button. */
    BUTTON,
    /** Like the normal game: text that does not fit is refused. */
    VANILLA
}
