import { SidebarInset, SidebarProvider, SidebarTrigger } from '@/components/ui/sidebar';
import { useAxiosInterceptor } from '@/hooks/axiosInterceptor';
import { useEffect } from 'react';
import { Outlet, useMatches } from 'react-router-dom';
import type { RouteHandle } from './ARouter';
import { DevRoleSwitcher } from './DevRoleSwitcher';
import Footer from './Footer';
import { CommonSidebar } from './SideBar';

export default function RootLayout() {
   useAxiosInterceptor();
   const matches = useMatches();
   const defaultOpen = true;

   const pageTitle = [...matches]
      .reverse()
      .map((match) => (match.handle as RouteHandle | undefined)?.title)
      .find(Boolean);

   useEffect(() => {
      document.title = pageTitle ? `${pageTitle} | HIStudy` : 'HIStudy';
   }, [pageTitle]);

   return (
      <SidebarProvider defaultOpen={defaultOpen}>
         <a
            href="#main-content"
            className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-50 focus:rounded-md focus:bg-background focus:px-4 focus:py-2 focus:text-sm focus:font-medium focus:text-foreground focus:shadow-md focus:outline-2 focus:outline-ring"
         >
            본문으로 건너뛰기
         </a>
         <CommonSidebar />

         <SidebarInset className="flex flex-col">
            <main
               id="main-content"
               tabIndex={-1}
               className="min-h-dvh flex-1 p-6 py-0 bg-gradient-to-b from-slate-50 to-slate-100 relative focus:outline-none focus-visible:outline-2 focus-visible:outline-ring"
            >
               <SidebarTrigger className="absolute top-2 left-4 block md:hidden" />
               <Outlet />
               <div className="h-[100px]" />
            </main>

            {import.meta.env.DEV && <DevRoleSwitcher />}

            <Footer />
         </SidebarInset>
      </SidebarProvider>
   );
}
