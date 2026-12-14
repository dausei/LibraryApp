// An error that is sent to the client as { error, message, ...extra } with an HTTP status
export class ApiError extends Error {
  constructor(status, code, message, extra = {}) {
    super(message);
    this.status = status;
    this.code = code;
    this.extra = extra;
  }
}

export const badRequest = (code, message, extra) => new ApiError(400, code, message, extra);
export const unauthorized = (code = 'unauthorized', message = 'Sign in to continue') => new ApiError(401, code, message);
export const notFound = (code, message) => new ApiError(404, code, message);
export const conflict = (code, message, extra) => new ApiError(409, code, message, extra);
