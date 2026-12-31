/** A user who signs in but has no profile: the profile of another user, `heldByUserId`, has the email of their account. */
export interface EmailConflictDto {
  userId: string;
  email: string;
  heldByUserId: string;
  heldByUsername?: string | null;
  /** `false` when nobody can sign in to that other profile any more. */
  holderHasAccount: boolean;
  since: string;
}

export interface ProfileRepairResponse {
  repaired: number;
  /** Tried again at the next repair. */
  failed: number;
  conflicts: EmailConflictDto[];
}
