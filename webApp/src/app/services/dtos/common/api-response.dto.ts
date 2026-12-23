import {HttpHeaders} from '@angular/common/http';

export interface ApiSuccess {
  successMessage: string;
}

/** Answer to an accepted sign-up. */
export interface ApiSignupSuccess extends ApiSuccess {
  /** The account opens only once its owner follows the link mailed to them. */
  emailConfirmationRequired: boolean;
}

export interface ApiError {
  code: number;
  errorMessages: string[];
}

export interface ApiFieldError extends ApiError {
  fieldErrors: Record<string, string[]>;
}

export interface RegistrationPayload {
  email: string | null;
  password: string | null;
  roles: string[] | null;
  userId: string | null;
  username: string | null;
}

export interface RequestOptions {
  headers?: HttpHeaders;
}
