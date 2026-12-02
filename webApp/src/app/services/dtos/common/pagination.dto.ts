export interface PaginatedResponse<T> {
  items: T[];
  currentPage: number;
  pageSize: number;
  totalCount: number; // int64
  totalPages: number;
  hasNext: boolean;
  hasPrevious: boolean;
}
