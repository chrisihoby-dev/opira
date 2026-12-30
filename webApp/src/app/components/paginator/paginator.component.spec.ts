import {TestBed} from '@angular/core/testing';
import {PaginatorComponent} from './paginator.component';

describe('PaginatorComponent', () => {
  function open(): HTMLElement {
    const fixture = TestBed.createComponent(PaginatorComponent);
    fixture.componentRef.setInput('label', 'Pages, above the list');
    fixture.detectChanges();
    return fixture.nativeElement;
  }

  it('says which of the two paginators of a page it is', () => {
    expect(open().querySelector('[role=navigation]')?.getAttribute('aria-label')).toBe('Pages, above the list');
  });

  it('gives each button a name that holds the word it shows, for someone who speaks to the computer', () => {
    const buttons = Array.from(open().querySelectorAll('button'));
    expect(buttons).toHaveLength(4);
    for (const button of buttons) {
      const words = button.getAttribute('aria-label')?.toLowerCase().split(' ');
      expect(words).toContain(button.textContent?.trim().toLowerCase());
    }
  });
});
