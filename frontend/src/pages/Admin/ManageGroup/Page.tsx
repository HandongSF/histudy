import { readAllGroups, readApplicants } from '@/apis/manager';
import { useMemo } from 'react';
import { useQueries } from 'react-query';
import GroupTable from './components/GroupTable';

export default function MatchedGroupListPage() {
   const [
      { data: groups, refetch: groupsRefetch, isLoading: groupsLoading },
      { data: ungroups, refetch: ungroupsRefetch, isLoading: ungroupsLoading },
   ] = useQueries([
      {
         queryKey: ['groups'],
         queryFn: readAllGroups,
         cacheTime: 5 * 60 * 1000,
      },
      {
         queryKey: ['ungroups'],
         queryFn: readApplicants,
         cacheTime: 5 * 60 * 1000,
      },
   ]);

   const flatGroups = useMemo(() => {
      if (!groups) return [];
      return groups.flatMap((group) => group.members);
   }, [groups]);

   const flatUngroups = useMemo(() => {
      if (!ungroups) return [];
      return ungroups.flatMap((ungroup) => ungroup);
   }, [ungroups]);
   return (
      <div className="min-h-screen p-4 sm:p-8 space-y-8">
         <h1 className="text-2xl font-bold">스터디 그룹 매칭 관리</h1>

         <section className="space-y-4">
            <h2 className="text-xl font-semibold">매칭된 그룹 목록</h2>

            <GroupTable
               groups={groups}
               loading={groupsLoading}
               refetch={() => {
                  void groupsRefetch();
                  void ungroupsRefetch();
               }}
               members={flatGroups}
            />
         </section>

         <section className="space-y-4">
            <h2 className="text-xl font-semibold">미매칭 학생 목록</h2>

            <GroupTable
               groups={groups}
               loading={ungroupsLoading}
               refetch={() => {
                  void groupsRefetch();
                  void ungroupsRefetch();
               }}
               members={flatUngroups}
            />
         </section>
      </div>
   );
}
