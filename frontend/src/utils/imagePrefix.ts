import { BACKEND_BASE_URL } from '@/const/endpoints';

export const REPORT_IMAGE_API_PREFIX = '/api/images/reports/';

const FIREBASE_STORAGE_PREFIX = 'https://firebasestorage.googleapis.com';

function isPassthroughUrl(imageUrl: string): boolean {
   return (
      imageUrl.startsWith('data:') ||
      imageUrl.startsWith('blob:') ||
      imageUrl.startsWith(FIREBASE_STORAGE_PREFIX) ||
      imageUrl.startsWith('/img/')
   );
}

export function addImagePrefix(imageUrl: string) {
   if (!imageUrl || isPassthroughUrl(imageUrl)) {
      return imageUrl;
   }

   if (imageUrl.includes(REPORT_IMAGE_API_PREFIX)) {
      if (!import.meta.env.VITE_PUBLIC_URL) {
         return imageUrl;
      }

      const startIndex = imageUrl.indexOf(REPORT_IMAGE_API_PREFIX);
      return `${BACKEND_BASE_URL ?? ''}${imageUrl.slice(startIndex)}`;
   }

   if (!import.meta.env.VITE_PUBLIC_URL) {
      return imageUrl;
   }

   const delimiter = import.meta.env.VITE_BACK_FILE_BASE_URL;
   const [, imageId] = imageUrl.split(delimiter);

   return BACKEND_BASE_URL + delimiter + imageId;
}

export function isProtectedReportImageUrl(imageUrl: string): boolean {
   if (!imageUrl || isPassthroughUrl(imageUrl)) {
      return false;
   }

   try {
      const parsed = new URL(imageUrl, window.location.origin);
      if (!parsed.pathname.includes(REPORT_IMAGE_API_PREFIX)) {
         return false;
      }

      if (parsed.origin === window.location.origin) {
         return true;
      }

      if (BACKEND_BASE_URL) {
         const backendOrigin = new URL(BACKEND_BASE_URL, window.location.origin).origin;
         return parsed.origin === backendOrigin;
      }

      return false;
   } catch {
      return false;
   }
}

// export function convert2CDNImageUrl(imageUrl: string) {
//    const cloudFrontUrl = import.meta.env.VITE_CLOUD_FRONT_BASE_URL;
//    const delimiter = import.meta.env.VITE_BACK_FILE_BASE_URL;
//    const [, imageKey] = imageUrl.split(delimiter);
//    return cloudFrontUrl + '/' + imageKey;
// }
