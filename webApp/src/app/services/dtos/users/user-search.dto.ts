import {PaginatedResponse} from '../common/pagination.dto';
import {UserDto} from './user.dto';

export type UserSearchPagedResponse = PaginatedResponse<UserDto>;

export interface UserSearchErrorDto {
  message: string;
  cause: string;
}
