import {Routes} from '@angular/router';
import {LoginComponent} from './pages/login/login.component';
import {SignupComponent} from './pages/signup/signup.component';
import {HomeComponent} from './pages/home/home.component';
import {ErroneousBooksComponent} from './pages/erroneous-books/erroneous-books.component';
import {ErroneousBookDetailComponent} from './pages/erroneous-book-detail/erroneous-book-detail.component';
import {BookDetailComponent} from './pages/book-detail/book-detail.component';
import {BookSearchComponent} from './pages/book-search/book-search.component';
import {BooksIntegrationComponent} from './pages/books-integration/books-integration.component';
import {BooksIntegrationHistoryComponent} from './pages/books-integration-history/books-integration-history.component';
import {BookEditComponent} from './pages/erroneous-book-edit/book-edit.component';
import {UserSearchComponent} from './pages/user-search/user-search.component';
import {UserEditComponent} from './pages/user-edit/user-edit.component';
import {AuthCallbackComponent} from './pages/auth-callback/auth-callback.component';
import {adminGuard} from './guards/admin.guard';

export const routes: Routes = [
  { path: '', component: HomeComponent, pathMatch: 'full' },
  { path: 'home', component: HomeComponent },
  {path: 'login', title: 'Sign in', component: LoginComponent},
  {path: 'signup', title: 'Create account', component: SignupComponent},
  {path: 'auth/callback', title: 'Signing you in', component: AuthCallbackComponent},
  {path: 'profile', title: 'Profile', component: UserEditComponent},
  {
    path: 'erroneous-books',
    title: 'Erroneous books',
    component: ErroneousBooksComponent,
    canActivate: [adminGuard],
  },
  {
    path: 'erroneous-books/:id',
    title: 'Erroneous book',
    component: ErroneousBookDetailComponent,
    canActivate: [adminGuard],
  },
  {
    path: 'erroneous-books/:id/edit',
    title: 'Edit book',
    component: BookEditComponent,
    canActivate: [adminGuard],
  },
  // Public catalog book details (accessible to everyone) and protected edit route
  {path: 'books/:id', title: 'Book', component: BookDetailComponent},
  {path: 'books/:id/edit', title: 'Edit book', component: BookEditComponent, canActivate: [adminGuard]},
  {path: 'search', title: 'Search the catalog', component: BookSearchComponent},
  {path: 'users/search', title: 'Users', component: UserSearchComponent, canActivate: [adminGuard]},
  {path: 'users/:id/edit', title: 'Edit user', component: UserEditComponent, canActivate: [adminGuard]},
  {
    path: 'books-integration',
    title: 'Books integration',
    component: BooksIntegrationComponent,
    canActivate: [adminGuard],
  },
  {
    path: 'books-integration/history',
    title: 'Operations Center',
    component: BooksIntegrationHistoryComponent,
    canActivate: [adminGuard],
  },
  {path: '**', redirectTo: 'home'},
];
