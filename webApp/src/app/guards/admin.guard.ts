import {inject} from '@angular/core';
import {CanActivateFn, Router} from '@angular/router';
import {SupabaseService} from '../services/supabase.service';
import {toObservable} from '@angular/core/rxjs-interop';
import {filter, map, take} from 'rxjs';

export const adminGuard: CanActivateFn = () => {
  const supabase = inject(SupabaseService);
  const router = inject(Router);

  return toObservable(supabase.session).pipe(
    filter((session) => session !== undefined),
    take(1),
    map(() => {
      if (supabase.isAdmin()) {
        return true;
      }
      return router.createUrlTree(['/home']);
    }),
  );
};
