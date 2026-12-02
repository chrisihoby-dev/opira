export interface UserDto {
  userId: string;
  username: string;
  email: string;
  emailVerified?: boolean;
  firstName?: string;
  name?: string;
  lastIp?: string;
  lastLogin?: string; // ISO string
  createdAt?: string; // ISO string
  updatedAt?: string; // ISO string
  roles?: string[]; // Added roles
  phoneNumber?: string;
  address?: string;
  picture?: string;
}

export interface RegistrationPayload {
  username: string;
  email: string;
  userId: string;
}

export interface UpdateProfilePayload {
  username?: string;
  email?: string;
  lastName?: string;
  firstName?: string;
  phoneNumber?: string;
  address?: string;
  picture?: string;
}

export interface AdminUpdateUserPayload extends UpdateProfilePayload {
  roles?: string[];
}
