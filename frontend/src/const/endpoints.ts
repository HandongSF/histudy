export const BACKEND_BASE_URL =
   import.meta.env?.VITE_BACK_BASE_URL ??
   (typeof process !== 'undefined' ? process.env?.VITE_BACK_BASE_URL : undefined);
