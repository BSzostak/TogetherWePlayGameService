package pl.domowka;

/** Błąd, którego treść pokazujemy graczowi. */
public class UserError extends RuntimeException {
    public UserError(String message) {
        super(message);
    }
}
