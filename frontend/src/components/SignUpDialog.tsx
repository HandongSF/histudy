import { userSignup } from '@/apis/users';
import { Button } from '@/components/ui/button';
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { useAuth } from '@/hooks/auth';
import { useHIState } from '@/hooks/HIState';
import { isRegisterModalState, userLoginInfoState } from '@/store/HISAtom';
import { formatApiErrorMessage } from '@/utils/apiError';
import { useRef, useState } from 'react';

import { toast } from 'sonner';

const nameConverter = (name: string) => {
   if (name.slice(-3) === '학부생') return name.slice(0, -3);
   return name;
};

const validateSid = (value: string): string | null => {
   if (value.length === 0) {
      return '학번을 입력해주세요.';
   }
   if (!/^\d{8}$/.test(value)) {
      return '8자리 숫자 학번을 정확히 입력해주세요.';
   }
   return null;
};

export default function SignUpDialog() {
   const [userLoginInfo, setUserLoginInfo] = useHIState(userLoginInfoState);
   const [isDialogOpen, setIsDialogOpen] = useHIState(isRegisterModalState);
   const { login } = useAuth();
   const [sid, setSid] = useState('');
   const [sidError, setSidError] = useState<string | null>(null);
   const [isSidTouched, setIsSidTouched] = useState(false);
   const [isLoading, setIsLoading] = useState(false);
   const sidInputRef = useRef<HTMLInputElement>(null);

   const handleOpenChange = (open: boolean) => {
      if (!open && !isLoading) {
         setIsDialogOpen(false);
         setUserLoginInfo(null);
         setSid('');
         setSidError(null);
         setIsSidTouched(false);
      }
   };

   const handleSidChange = (e: React.ChangeEvent<HTMLInputElement>) => {
      const nextValue = e.target.value;
      setSid(nextValue);
      if (sidError && validateSid(nextValue) === null) {
         setSidError(null);
      }
   };

   const handleSidBlur = () => {
      setIsSidTouched(true);
      setSidError(validateSid(sid));
   };

   const handleSubmit = async (e: React.FormEvent) => {
      e.preventDefault();

      const errorMessage = validateSid(sid);
      if (errorMessage) {
         setIsSidTouched(true);
         setSidError(errorMessage);
         sidInputRef.current?.focus();
         toast.error(errorMessage);
         return;
      }

      if (!userLoginInfo || !userLoginInfo.credential) {
         toast.error('로그인 정보가 없습니다.');
         return;
      }

      setIsLoading(true);

      try {
         const newUser = {
            credential: userLoginInfo.credential,
            name: nameConverter(userLoginInfo.name),
            sid: sid,
         };

         const res = await userSignup(newUser);
         login(res.tokens.accessToken, res.tokens.refreshToken, res.role);
         setIsDialogOpen(false);
         setUserLoginInfo(null);

         setSid('');
         setSidError(null);
         setIsSidTouched(false);
      } catch (error) {
         toast.error(formatApiErrorMessage(error, '회원가입 중 오류가 발생했습니다.'));
      } finally {
         setIsLoading(false);
      }
   };

   const describedBy = [sidError ? 'sid-error' : null, 'sid-hint'].filter(Boolean).join(' ');

   return (
      <Dialog open={isDialogOpen} onOpenChange={handleOpenChange}>
         <DialogContent className="sm:max-w-[425px] overscroll-contain">
            <DialogHeader>
               <DialogTitle className="text-center text-xl">정보 입력하기</DialogTitle>
               <DialogDescription className="text-center">회원가입을 위해 학번을 입력해주세요</DialogDescription>
            </DialogHeader>

            <form onSubmit={handleSubmit} className="space-y-6 mt-4" noValidate>
               {/* 사용자 정보 표시 (읽기 전용) */}
               <div className="space-y-4">
                  <div className="flex flex-col gap-2">
                     <Label htmlFor="name">이름</Label>
                     <Input id="name" name="name" value={userLoginInfo?.name || ''} disabled className="bg-muted" />
                  </div>

                  <div className="flex flex-col gap-2">
                     <Label htmlFor="email">이메일</Label>
                     <Input
                        id="email"
                        name="email"
                        type="email"
                        value={userLoginInfo?.email || ''}
                        disabled
                        className="bg-muted"
                     />
                  </div>

                  <div className="flex flex-col gap-2">
                     <Label htmlFor="sid">
                        학번 <span aria-hidden="true">*</span>
                     </Label>
                     <span id="sid-hint" className="text-xs text-muted-foreground">
                        숫자 8자리를 입력해주세요.
                     </span>
                     <Input
                        ref={sidInputRef}
                        id="sid"
                        name="sid"
                        type="text"
                        inputMode="numeric"
                        pattern="\d{8}"
                        required
                        autoComplete="off"
                        autoCorrect="off"
                        spellCheck={false}
                        enterKeyHint="done"
                        placeholder="8자리 학번을 입력하세요"
                        value={sid}
                        onChange={handleSidChange}
                        onBlur={handleSidBlur}
                        maxLength={8}
                        aria-invalid={isSidTouched && sidError ? 'true' : undefined}
                        aria-describedby={describedBy}
                        className="text-center"
                     />
                     {isSidTouched && sidError && (
                        <p id="sid-error" role="alert" className="text-sm text-destructive">
                           {sidError}
                        </p>
                     )}
                  </div>
               </div>

               <div className="flex justify-center pt-4">
                  <Button type="submit" disabled={isLoading} className="w-24">
                     {isLoading ? '처리중...' : '가입완료'}
                  </Button>
               </div>
            </form>
         </DialogContent>
      </Dialog>
   );
}
