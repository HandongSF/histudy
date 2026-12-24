import { safeSetHTML } from '@/utils/sanitizeHtml';
import { useEffect, useRef } from 'react';

interface SanitizedHtmlProps {
   html: string;
   className?: string;
}

export function SanitizedHtml({ html, className }: SanitizedHtmlProps) {
   const containerRef = useRef<HTMLDivElement>(null);

   useEffect(() => {
      const el = containerRef.current;
      if (!el) return;

      if (!html) {
         el.textContent = '';
         return;
      }

      let isCancelled = false;

      void safeSetHTML(el, html).catch(() => {
         if (!isCancelled && containerRef.current) {
            containerRef.current.textContent = '';
         }
      });

      return () => {
         isCancelled = true;
      };
   }, [html]);

   return <div ref={containerRef} className={className} />;
}
