import {signal} from '@angular/core';
import {TestBed} from '@angular/core/testing';
import {ActivatedRouteSnapshot, provideRouter, Router, RouterStateSnapshot, UrlTree} from '@angular/router';
import {Session} from '@supabase/supabase-js';
import {Observable} from 'rxjs';
import {SupabaseService} from '../services/supabase.service';
import {adminGuard} from './admin.guard';

describe('adminGuard', () => {
  /** Opens an admin page while the session is [initial]; `answers` fills as the guard decides. */
  function open(initial: Session | null | undefined, admin: boolean) {
    const session = signal(initial);
    TestBed.configureTestingModule({
      providers: [provideRouter([]), {provide: SupabaseService, useValue: {session, isAdmin: () => admin}}],
    });
    const answers: (boolean | UrlTree)[] = [];
    TestBed.runInInjectionContext(() => {
      const decision = adminGuard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot);
      (decision as Observable<boolean | UrlTree>).subscribe((answer) => answers.push(answer));
    });
    TestBed.tick();
    return {session, answers};
  }

  const home = () => TestBed.inject(Router).createUrlTree(['/home']);

  it('lets an admin in', () => {
    expect(open({} as Session, true).answers).toEqual([true]);
  });

  it('sends a user who is not an admin to the home page', () => {
    expect(open({} as Session, false).answers).toEqual([home()]);
  });

  it('sends a visitor who is not signed in to the home page', () => {
    expect(open(null, false).answers).toEqual([home()]);
  });

  it('decides nothing while the session is still being read, so a reload does not throw an admin out', () => {
    const {session, answers} = open(undefined, true);
    expect(answers).toEqual([]);

    session.set({} as Session);
    TestBed.tick();

    expect(answers).toEqual([true]);
  });
});
