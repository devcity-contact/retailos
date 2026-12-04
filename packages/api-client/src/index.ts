// Public entry of @retailos/api-client: the typed client generated from the backend's OpenAPI document
// (openapi-typescript + openapi-fetch; generated code goes in src/generated/), and the hand-written
// Problem Details handling every call shares (WEB-05).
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
