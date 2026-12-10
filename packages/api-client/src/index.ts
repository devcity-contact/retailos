// Public entry of @retailos/api-client: the typed clients generated from the backend's OpenAPI documents
// (CORE-11: openapi-typescript + openapi-fetch, generated code in src/generated/), and the hand-written
// Problem Details handling every call shares (WEB-05).
export { clientFor, createApiClient, createSyncClient, type ClientOptions } from "./client";
export type { components as ApiComponents, paths as ApiPaths } from "./generated/api";
export type { components as SyncComponents, paths as SyncPaths } from "./generated/sync";
export {
  ApiError,
  fieldErrorSchema,
  isValidationProblem,
  problemFrom,
  problemSchema,
  VALIDATION_FAILED,
  type FieldError,
  type Problem,
} from "./problem";
