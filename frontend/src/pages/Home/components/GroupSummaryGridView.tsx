import { Badge } from '@/components/ui/badge';
import { Card } from '@/components/ui/card';
import { Team } from '@/interface/teams';
import { Clock, FileText, Trophy, Users } from 'lucide-react';

interface GroupSummaryGridViewProps {
   studyGroups: Team[];
}

export default function GroupSummaryGridView({ studyGroups }: GroupSummaryGridViewProps) {
   return (
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
         {studyGroups.map((group, idx) => (
            <Card key={group.id} className="py-0">
               <div className="p-5 flex flex-col gap-3 min-w-0">
                  <div className="flex items-center justify-between gap-2">
                     <Badge
                        variant={idx + 1 <= 3 ? 'default' : 'outline'}
                        className={`
                           ${idx + 1 === 1 ? 'bg-yellow-500 hover:bg-yellow-600' : ''}
                           ${idx + 1 === 2 ? 'bg-slate-400 hover:bg-slate-500' : ''}
                           ${idx + 1 === 3 ? 'bg-amber-700 hover:bg-amber-800' : ''}
                        `}
                     >
                        <Trophy aria-hidden="true" className="h-3 w-3 mr-1" />
                        {idx + 1}위
                     </Badge>
                     <div className="flex items-center text-sm text-muted-foreground">
                        <Users aria-hidden="true" className="h-4 w-4 mr-1" />
                        <span>{group.members.length}명</span>
                     </div>
                  </div>

                  <h3 className="text-lg font-bold tracking-tight">Group {group.id}</h3>

                  <div className="grid grid-cols-2 gap-2">
                     <div className="rounded-lg bg-muted/60 px-3 py-2 flex items-center gap-1.5 text-sm font-medium">
                        <FileText aria-hidden="true" className="h-4 w-4 text-emerald-500 shrink-0" />
                        <span>{group.reports}개</span>
                     </div>
                     <div className="rounded-lg bg-muted/60 px-3 py-2 flex items-center gap-1.5 text-sm font-medium">
                        <Clock aria-hidden="true" className="h-4 w-4 text-blue-500 shrink-0" />
                        <span>{group.totalMinutes}분</span>
                     </div>
                  </div>

                  <div
                     className="pt-3 border-t border-border text-xs text-muted-foreground truncate"
                     title={group.members.join(', ')}
                  >
                     {group.members.join(', ')}
                  </div>
               </div>
            </Card>
         ))}
      </div>
   );
}
