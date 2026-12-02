import {inject, Injectable} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {Observable} from 'rxjs';
import {BookDto} from './dtos/book/book.dto';
import {environment} from '../../environments/environment';
import {RequestOptions} from './dtos/common/api-response.dto';
import {ErroneousBookDto} from './dtos/book-search/book-search.dto';

@Injectable({providedIn: 'root'})
export class BookService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = environment.apiBaseUrl;

  /** GET /books/{id} */
  getBookById(id: string, options: RequestOptions = {}): Observable<BookDto> {
    const url = `${this.baseUrl}/books/${id}`;
    return this.http.get<BookDto>(url, {headers: options.headers});
  }

  /**
   * GET /books/erroneous/{id}
   * Retrieve the full details of a specific erroneous book by its ID.
   */
  getErroneousBookById(id: string, options: RequestOptions = {}): Observable<ErroneousBookDto> {
    const url = `${this.baseUrl}/books/erroneous/${id}`;
    return this.http.get<ErroneousBookDto>(url, {headers: options.headers});
  }
}
