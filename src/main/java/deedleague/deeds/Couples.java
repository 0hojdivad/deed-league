package deedleague.deeds;

/**
 * What the deeds component needs from the groups component: whether two people share a spouse group,
 * so a deed confirmed between them is recorded as a couple's deed. Implemented by the groups
 * component. Design: docs/intent/deeds/deeds-design.md § A couple's deed
 */
public interface Couples {

    /** Whether {@code a} and {@code b} are the two partners of one spouse group now. */
    boolean share(long a, long b);
}
