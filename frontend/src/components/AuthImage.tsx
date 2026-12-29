import { cn } from '@/lib/utils';
import axiosInstance from '@/utils/axiosInstance';
import { addImagePrefix, isProtectedReportImageUrl } from '@/utils/imagePrefix';
import { ImageOff } from 'lucide-react';
import { type ReactNode, useEffect, useState } from 'react';
import { useQuery } from 'react-query';

interface AuthImageProps {
   src?: string | null;
   fallbackSrc?: string;
   fallback?: ReactNode;
   alt: string;
   className?: string;
   width?: number;
   height?: number;
   loading?: 'lazy' | 'eager';
   decoding?: 'async' | 'sync' | 'auto';
}

export function AuthImage({
   src,
   fallbackSrc,
   fallback,
   alt,
   className,
   width,
   height,
   loading,
   decoding,
}: AuthImageProps) {
   const resolvedSrc = src ? addImagePrefix(src) : null;
   const requiresAuth = Boolean(resolvedSrc && isProtectedReportImageUrl(resolvedSrc));

   const { data: blob, isError } = useQuery(
      ['authImage', resolvedSrc],
      async () => {
         const response = await axiosInstance.get<Blob>(resolvedSrc!, {
            responseType: 'blob',
         });
         return response.data;
      },
      {
         enabled: requiresAuth,
         retry: false,
         staleTime: 5 * 60 * 1000,
         cacheTime: 10 * 60 * 1000,
      },
   );

   const [objectUrlEntry, setObjectUrlEntry] = useState<{ src: string; url: string } | null>(null);

   useEffect(() => {
      if (!requiresAuth || !resolvedSrc || !blob) {
         setObjectUrlEntry(null);
         return;
      }

      const url = URL.createObjectURL(blob);
      setObjectUrlEntry({ src: resolvedSrc, url });

      return () => {
         URL.revokeObjectURL(url);
      };
   }, [requiresAuth, resolvedSrc, blob]);

   const objectUrl = objectUrlEntry?.src === resolvedSrc ? objectUrlEntry.url : null;

   const renderFallback = () => {
      if (fallback !== undefined) {
         return fallback;
      }
      if (fallbackSrc) {
         return (
            <img
               src={fallbackSrc}
               alt={alt}
               width={width}
               height={height}
               loading={loading}
               decoding={decoding}
               className={className}
            />
         );
      }
      return null;
   };

   if (!resolvedSrc) {
      return renderFallback();
   }

   if (!requiresAuth) {
      return (
         <img
            src={resolvedSrc}
            alt={alt}
            width={width}
            height={height}
            loading={loading}
            decoding={decoding}
            className={className}
         />
      );
   }

   if (isError) {
      if (fallback !== undefined || fallbackSrc) {
         return renderFallback();
      }
      return (
         <div
            role="img"
            aria-label={alt}
            className={cn(
               'flex flex-col items-center justify-center gap-1 bg-muted text-muted-foreground text-xs',
               className,
            )}
         >
            <ImageOff aria-hidden="true" className="h-5 w-5" />
            <span>이미지를 불러올 수 없습니다</span>
         </div>
      );
   }

   if (!objectUrl) {
      return <div aria-hidden="true" className={cn('animate-pulse bg-muted', className)} />;
   }

   return (
      <img
         src={objectUrl}
         alt={alt}
         width={width}
         height={height}
         loading={loading}
         decoding={decoding}
         className={className}
      />
   );
}
