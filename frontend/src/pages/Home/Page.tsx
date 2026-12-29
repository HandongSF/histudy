import { getPublicBanners } from '@/apis/banner';
import { getAllTeamsForRank } from '@/apis/rank';

import { NoData } from '@/components/NoData';
import TeamInfoModal from '@/components/TeamInfoModal';
import { WaveLoading } from '@/components/WaveLoading';
import { useHIStateValue } from '@/hooks/HIState';
import { PublicBanner } from '@/interface/banner';
import { Team } from '@/interface/teams';
import GroupSummaryGridView from '@/pages/Home/components/GroupSummaryGridView';
import GroupGridView from '@/pages/Rank/components/GroupGridView';
import { roleState } from '@/store/HISAtom';
import { Trophy } from 'lucide-react';
import { useEffect, useMemo, useState } from 'react';
import { useQuery } from 'react-query';
import StatsDashboard from './components/activity-dashboard';
import SignUpDialog from '@/components/SignUpDialog';
import { maskName } from '@/utils/masking';
import { getBannerAltText, getSafeExternalUrl } from '@/utils/banner';
import EmblaCarousel from './components/EmblaCarousel';

export default function HomePage() {
   const role = useHIStateValue(roleState);
   const isLoggedIn = role !== 'NONUSER';

   const { data, isLoading } = useQuery(['AllTeamRanks', isLoggedIn], () => getAllTeamsForRank(isLoggedIn), {
      cacheTime: 10 * 60 * 1000,
      refetchOnWindowFocus: false,
   });
   const {
      data: banners,
      isLoading: isBannerLoading,
      isError: isBannerError,
      refetch: refetchBanners,
   } = useQuery<PublicBanner[]>(['publicBanners'], getPublicBanners, {
      staleTime: 10 * 60 * 1000,
      refetchOnWindowFocus: false,
   });
   const [modalInfo, setModalInfo] = useState<Team | null>(null);

   useEffect(() => {
      if (!isLoggedIn) {
         setModalInfo(null);
      }
   }, [isLoggedIn]);

   const teams = useMemo(() => {
      if (!data) return [];
      return data.teams.map((team) => ({
         ...team,
         members: team.members.map((name) => maskName(name)),
      }));
   }, [data]);

   if (isLoading) {
      return <WaveLoading />;
   }

   return (
      <div className="flex flex-col min-h-screen bg-muted/40">
         <h1 className="sr-only">HIStudy 홈</h1>
         <div className="min-h-screen ">
            <div className="container mx-auto py-8 px-4 flex flex-col gap-8">
               <div className="w-full rounded-lg h-[350px] bg-gradient-to-r from-blue-100 to-blue-200 flex items-center justify-center relative overflow-hidden">
                  <div className="absolute inset-0 bg-blue-50/30"></div>
                  <div className="absolute top-10 left-10 w-32 h-32 bg-white/20 rounded-full blur-xl"></div>
                  <div className="absolute bottom-10 right-10 w-48 h-48 bg-white/10 rounded-full blur-2xl"></div>

                  {isBannerLoading ? (
                     <WaveLoading className="relative z-10" height="100%" />
                  ) : isBannerError && !banners ? (
                     <NoData
                        title="배너를 불러오지 못했습니다"
                        description="잠시 후 다시 시도해주세요."
                        actionText="다시 시도"
                        onAction={() => {
                           void refetchBanners();
                        }}
                        className="relative z-10 h-full w-full border-0 bg-transparent shadow-none"
                     />
                  ) : banners && banners.length > 0 ? (
                     <EmblaCarousel className="h-full w-full">
                        {banners.map((banner, index) => {
                           const safeRedirectUrl = getSafeExternalUrl(banner.redirectUrl);
                           const isPrimaryBanner = index === 0;
                           const image = (
                              <img
                                 src={banner.imageUrl}
                                 alt={getBannerAltText(banner)}
                                 loading={isPrimaryBanner ? 'eager' : 'lazy'}
                                 fetchPriority={isPrimaryBanner ? 'high' : 'low'}
                                 decoding="async"
                                 className="relative z-10 h-full w-full object-cover"
                                 draggable={false}
                              />
                           );

                           if (!safeRedirectUrl) {
                              return (
                                 <div key={banner.id} className="block h-full w-full">
                                    {image}
                                 </div>
                              );
                           }

                           return (
                              <a
                                 key={banner.id}
                                 href={safeRedirectUrl}
                                 target="_blank"
                                 rel="noopener noreferrer"
                                 className="block h-full w-full"
                              >
                                 {image}
                              </a>
                           );
                        })}
                     </EmblaCarousel>
                  ) : (
                     <NoData
                        title="표시할 배너가 없습니다"
                        description="현재 노출 중인 홈 배너가 없습니다."
                        className="relative z-10 h-full w-full border-0 bg-transparent shadow-none"
                     />
                  )}
               </div>

               <section className="container mx-auto flex flex-col gap-8">
                  <h2 className="text-2xl md:text-3xl font-extrabold tracking-tight text-slate-800 dark:text-slate-100">
                     <Trophy className="inline-block w-10 h-10 mr-3 text-amber-500" />
                     현재 활발한 스터디 그룹
                  </h2>

                  {teams.length === 0 ? (
                     <NoData title="현재 그룹이 없습니다" description="현재 스터디 그룹이 없습니다." />
                  ) : isLoggedIn ? (
                     <>
                        <TeamInfoModal selectedTeam={modalInfo} closeModal={() => setModalInfo(null)} />

                        <GroupGridView studyGroups={teams.slice(0, 3) || []} setModalInfo={setModalInfo} />
                     </>
                  ) : (
                     <GroupSummaryGridView studyGroups={teams.slice(0, 3)} />
                  )}
               </section>

               <section className="container mx-auto flex flex-col gap-4">
                  <h2 className="text-2xl md:text-3xl font-extrabold tracking-tight text-slate-800 dark:text-slate-100">
                     스터디 활동 현황
                  </h2>

                  <div className="flex-1 container mx-auto">
                     <StatsDashboard />
                  </div>
               </section>
            </div>
         </div>
         <SignUpDialog />
      </div>
   );
}
