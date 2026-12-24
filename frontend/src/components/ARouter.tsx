import { createBrowserRouter } from 'react-router-dom';

import { paths } from '@/const/paths';
import { ErrorElement } from './ErrorElement';
import PrivateRoute from './PrivateRoute';
import RootLayout from './RootLayout';

export interface RouteHandle {
   title?: string;
}

export const router = createBrowserRouter([
   {
      path: '/',
      element: <RootLayout />,
      errorElement: <ErrorElement />,
      children: [
         {
            path: paths.root,
            handle: { title: '홈' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/Home/Page')).default,
            }),
         },
         {
            path: paths.ranks.root,
            handle: { title: '스터디 랭킹' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/Rank/Page')).default,
            }),
         },
         {
            path: paths.reports.root,
            handle: { title: '레포트 목록' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/ReportList/Page')).default,
            }),
         },
         {
            path: paths.reports.add,
            handle: { title: '새 보고서 작성' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/ReportAdd/Page')).default,
            }),
         },
         {
            path: paths.reports.oneReport(':id'),
            handle: { title: '보고서 상세' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/ReportDetail/Page')).default,
            }),
         },
         {
            path: paths.reports.edit(':id'),
            handle: { title: '보고서 수정' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/ReportEdit/Page')).default,
            }),
         },
         {
            path: paths.application.root,
            handle: { title: '스터디 신청 내역' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/OverviewApplication/Page')).default,
            }),
         },
         {
            path: paths.application.add,
            handle: { title: '스터디 신청' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/StudyApplication/Page')).default,
            }),
         },
         {
            path: paths.myGroup.root,
            handle: { title: '마이 스터디' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/MyStudyGroup/Page')).default,
            }),
         },
         {
            path: paths.profile.root,
            handle: { title: '나의 프로필' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/Profile/Page')).default,
            }),
         },
         {
            path: paths.admin.manageClass,
            handle: { title: '수업 관리' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/Admin/ManageClass/Page')).default,
            }),
         },
         {
            path: paths.admin.manageGroup,
            handle: { title: '스터디 그룹 매칭 관리' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/Admin/ManageGroup/Page')).default,
            }),
         },
         {
            path: paths.admin.manageStudy,
            handle: { title: '그룹별 활동 조회' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/Admin/ManageStudy/Page')).default,
            }),
         },
         {
            path: paths.admin.createGroup,
            handle: { title: '스터디 그룹 생성' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/Admin/CreateGroup/Page')).default,
            }),
         },
         {
            path: paths.admin.manageStudent,
            handle: { title: '스터디 신청자 정보 조회' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/Admin/ManageStudent/Page')).default,
            }),
         },
         {
            path: paths.admin.manageReport,
            handle: { title: '그룹 레포트 목록' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/Admin/ReportList/Page')).default,
            }),
         },
         {
            path: paths.admin.manageSemester,
            handle: { title: '학기 관리' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/Admin/ManageSemester/Page')).default,
            }),
         },
         {
            path: paths.admin.manageBanner,
            handle: { title: '배너 관리' } satisfies RouteHandle,
            lazy: async () => {
               const ManageBannerPage = (await import('@/pages/Admin/ManageBanner/Page')).default;
               return {
                  Component: () => <PrivateRoute component={<ManageBannerPage />} />,
               };
            },
         },

         // 테스트를 위한 공간
         ...(import.meta.env.DEV
            ? [
                 {
                    path: paths.test.state,
                    handle: { title: '상태 테스트' } satisfies RouteHandle,
                    lazy: async () => ({
                       Component: (await import('./histate-test')).default,
                    }),
                 },
              ]
            : []),

         // Else
         {
            path: paths.notFound,
            handle: { title: '페이지를 찾을 수 없습니다' } satisfies RouteHandle,
            lazy: async () => ({
               Component: (await import('@/pages/404')).default,
            }),
         },
      ],
   },
]);
