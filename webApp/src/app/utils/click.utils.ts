const INTERACTIVE = 'a, button, summary, details, input, select, textarea, label';

/**
 * Whether a click landed on something that has its own action (a link, a button, a fold-out).
 * A row or a card that opens a book on click must leave these alone.
 */
export function isOnInteractiveElement(event: Event): boolean {
  return event.target instanceof Element && event.target.closest(INTERACTIVE) !== null;
}
