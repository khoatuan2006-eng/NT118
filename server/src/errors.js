class ApiError extends Error {
  constructor(status, code, message, extra = undefined) {
    super(message);
    this.status = status;
    this.code = code;
    this.extra = extra;
    this.headers = undefined;
  }
}
module.exports = { ApiError };
