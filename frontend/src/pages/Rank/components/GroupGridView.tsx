import { AuthImage } from '@/components/AuthImage';
import { Card } from '@/components/ui/card';
import { Badge } from '@/components/ui/badge';
import { Clock, FileText, Trophy, Users } from 'lucide-react';
import { Team } from '@/interface/teams';

interface GroupGridViewProps {
   studyGroups: Team[];

   setModalInfo: (teamInfo: Team) => void;
}

export default function GroupGridView({ studyGroups, setModalInfo }: GroupGridViewProps) {
   return (
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
         {studyGroups.map((group, idx) => (
            <Card key={group.id} className="overflow-hidden hover:shadow-lg transition-shadow group py-0">
               {/* 카드 전체를 감싸는 컨테이너 */}
               <div className="relative h-[280px]">
                  <button
                     type="button"
                     onClick={() => setModalInfo(group)}
                     aria-label={`Team ${group.id} 상세 정보 보기`}
                     className="absolute inset-0 z-10 cursor-pointer rounded-xl focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-ring"
                  />
                  {/* 이미지 컨테이너 */}
                  <div className="absolute inset-0 z-0">
                     <AuthImage
                        src={group.thumbnail}
                        fallbackSrc="/img/mainImg2.jpg"
                        alt={`${group.id} 팀 사진`}
                        width={400}
                        height={280}
                        loading="lazy"
                        decoding="async"
                        className="w-full h-full object-cover"
                     />

                     {/* 랭킹 뱃지 - 항상 보임 */}
                     <div className="absolute top-2 left-2">
                        <Badge
                           variant={idx + 1 <= 3 ? 'default' : 'outline'}
                           className={`
                    bg-slate-100
                  ${idx + 1 === 1 ? 'bg-yellow-500 hover:bg-yellow-600' : ''}
                  ${idx + 1 === 2 ? 'bg-slate-400 hover:bg-slate-500' : ''}
                  ${idx + 1 === 3 ? 'bg-amber-700 hover:bg-amber-800' : ''}
                  
                `}
                        >
                           <Trophy aria-hidden="true" className="h-3 w-3 mr-1" />
                           {idx + 1}위
                        </Badge>
                     </div>
                  </div>

                  {/* 정보 패널 - 호버, 포커스, 터치 환경에서 표시 */}
                  <div className="pointer-events-none absolute bottom-0 left-0 right-0 z-20 bg-white p-4 transform translate-y-full group-hover:translate-y-0 group-focus-within:translate-y-0 [@media(hover:none)]:translate-y-0 transition-transform duration-300 ease-in-out">
                     <div className="flex justify-between items-center">
                        <h3 className="text-lg font-bold">{group.id}</h3>
                        <div className="flex items-center text-sm text-muted-foreground">
                           <Users aria-hidden="true" className="h-4 w-4 mr-1" />
                           <span>{group.members.length}명</span>
                        </div>
                     </div>

                     <div className="flex justify-between mt-2 text-sm">
                        <div className="flex items-center">
                           <FileText aria-hidden="true" className="h-4 w-4 mr-1 text-emerald-500" />
                           <span>{group.reports}개</span>
                        </div>
                        <div className="flex items-center">
                           <Clock aria-hidden="true" className="h-4 w-4 mr-1 text-blue-500" />
                           <span>{group.totalMinutes}분</span>
                        </div>
                     </div>

                     <div className="mt-2 text-xs text-muted-foreground">
                        <p>{group.members.join(', ')}</p>
                     </div>
                  </div>
               </div>
            </Card>
         ))}
      </div>
   );
}
