import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { EmblaOptionsType } from 'embla-carousel';
import Autoplay from 'embla-carousel-autoplay';
import useEmblaCarousel from 'embla-carousel-react';
import { ChevronLeft, ChevronRight, Pause, Play } from 'lucide-react';
import { cn } from '@/lib/utils';

type PropType = {
   children: React.ReactNode;
   options?: EmblaOptionsType;
   className?: string;
   ariaLabel?: string;
};

const CAROUSEL_OPTIONS: EmblaOptionsType = { loop: true };

const getInitialReducedMotion = () => {
   if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
      return false;
   }
   return window.matchMedia('(prefers-reduced-motion: reduce)').matches;
};

export default function EmblaCarousel({ children, className, options, ariaLabel = '공지 배너' }: PropType) {
   const slides = useMemo(() => React.Children.toArray(children), [children]);
   const slideCount = slides.length;

   const [prefersReducedMotion, setPrefersReducedMotion] = useState(getInitialReducedMotion);
   const [selectedIndex, setSelectedIndex] = useState(0);
   const [isPlaying, setIsPlaying] = useState(() => !getInitialReducedMotion());
   const [announcement, setAnnouncement] = useState('');
   const userInitiatedRef = useRef(false);

   const [autoplayPlugin] = useState(() =>
      Autoplay({
         playOnInit: !getInitialReducedMotion(),
         stopOnInteraction: false,
      }),
   );

   const [emblaRef, emblaApi] = useEmblaCarousel(options ?? CAROUSEL_OPTIONS, [autoplayPlugin]);

   useEffect(() => {
      if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
         return;
      }

      const mediaQuery = window.matchMedia('(prefers-reduced-motion: reduce)');
      const handleChange = (event: MediaQueryListEvent) => {
         setPrefersReducedMotion(event.matches);
         const autoplay = emblaApi?.plugins()?.autoplay;
         if (!autoplay) return;
         if (event.matches) {
            autoplay.stop();
            setIsPlaying(false);
         } else {
            autoplay.play();
            setIsPlaying(true);
         }
      };

      mediaQuery.addEventListener('change', handleChange);
      return () => {
         mediaQuery.removeEventListener('change', handleChange);
      };
   }, [emblaApi]);

   useEffect(() => {
      if (!emblaApi) return;

      const handleSelect = () => {
         const nextIndex = emblaApi.selectedScrollSnap();
         setSelectedIndex(nextIndex);
         if (userInitiatedRef.current) {
            setAnnouncement(`배너 ${nextIndex + 1} / ${slideCount}`);
            userInitiatedRef.current = false;
         }
      };

      handleSelect();
      emblaApi.on('select', handleSelect);
      emblaApi.on('reInit', handleSelect);

      return () => {
         emblaApi.off('select', handleSelect);
         emblaApi.off('reInit', handleSelect);
      };
   }, [emblaApi, slideCount]);

   const handlePrev = useCallback(() => {
      if (!emblaApi) return;
      userInitiatedRef.current = true;
      emblaApi.scrollPrev();
   }, [emblaApi]);

   const handleNext = useCallback(() => {
      if (!emblaApi) return;
      userInitiatedRef.current = true;
      emblaApi.scrollNext();
   }, [emblaApi]);

   const handleScrollTo = useCallback(
      (index: number) => {
         if (!emblaApi || index === selectedIndex) return;
         userInitiatedRef.current = true;
         emblaApi.scrollTo(index);
      },
      [emblaApi, selectedIndex],
   );

   const handleToggleAutoplay = useCallback(() => {
      const autoplay = emblaApi?.plugins()?.autoplay;
      if (!autoplay) return;
      if (isPlaying) {
         autoplay.stop();
         setIsPlaying(false);
      } else {
         autoplay.play();
         setIsPlaying(true);
      }
   }, [emblaApi, isPlaying]);

   return (
      <section
         role="region"
         aria-roledescription="carousel"
         aria-label={ariaLabel}
         className={cn('embla relative', className)}
      >
         {slideCount > 1 && (
            <div className="pointer-events-none absolute inset-x-3 top-1/2 z-20 flex -translate-y-1/2 items-center justify-between">
               <button
                  type="button"
                  onClick={handlePrev}
                  aria-label="이전 배너"
                  className="pointer-events-auto flex h-9 w-9 touch-manipulation items-center justify-center rounded-full bg-black/50 text-white transition-colors hover:bg-black/70 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white"
               >
                  <ChevronLeft aria-hidden="true" className="h-5 w-5" />
               </button>
               <button
                  type="button"
                  onClick={handleNext}
                  aria-label="다음 배너"
                  className="pointer-events-auto flex h-9 w-9 touch-manipulation items-center justify-center rounded-full bg-black/50 text-white transition-colors hover:bg-black/70 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-white"
               >
                  <ChevronRight aria-hidden="true" className="h-5 w-5" />
               </button>
            </div>
         )}

         <div className="embla__viewport" ref={emblaRef}>
            <div className="embla__container">
               {slides.map((child, index) => (
                  <div
                     className="embla__slide"
                     key={index}
                     role="group"
                     aria-roledescription="slide"
                     aria-label={`${index + 1} / ${slideCount}`}
                  >
                     {child}
                  </div>
               ))}
            </div>
         </div>

         <p className="sr-only" role="status" aria-live="polite">
            {announcement}
         </p>

         {slideCount > 1 && (
            <div className="absolute bottom-3 left-1/2 z-20 flex -translate-x-1/2 items-center gap-1 rounded-full bg-black/45 px-2 py-1 backdrop-blur-xs">
               <button
                  type="button"
                  onClick={handleToggleAutoplay}
                  aria-label={isPlaying ? '자동 재생 일시정지' : '자동 재생 시작'}
                  disabled={prefersReducedMotion && !isPlaying}
                  className="flex h-6 w-6 touch-manipulation items-center justify-center rounded-full text-white transition-colors hover:bg-white/20 focus-visible:outline-2 focus-visible:outline-white disabled:opacity-60"
               >
                  {isPlaying ? (
                     <Pause aria-hidden="true" className="h-3.5 w-3.5" />
                  ) : (
                     <Play aria-hidden="true" className="h-3.5 w-3.5" />
                  )}
               </button>
               <nav aria-label="배너 선택" className="flex items-center">
                  {slides.map((_, index) => {
                     const isActive = index === selectedIndex;
                     return (
                        <button
                           key={index}
                           type="button"
                           onClick={() => handleScrollTo(index)}
                           aria-label={`${index + 1}번 배너로 이동`}
                           aria-current={isActive ? 'true' : undefined}
                           className="flex h-6 min-w-6 touch-manipulation items-center justify-center rounded-full px-1 focus-visible:outline-2 focus-visible:outline-white"
                        >
                           <span
                              aria-hidden="true"
                              className={cn(
                                 'block h-2 rounded-full transition-all',
                                 isActive ? 'w-5 bg-white ring-1 ring-black/20' : 'w-2 bg-white/55 hover:bg-white/80',
                              )}
                           />
                        </button>
                     );
                  })}
               </nav>
            </div>
         )}
      </section>
   );
}
