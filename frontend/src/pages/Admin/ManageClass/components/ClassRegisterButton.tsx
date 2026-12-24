import { importCourses } from '@/apis/course';
import { ConfirmDialog } from '@/components/ConfirmDialog';
import { Button } from '@/components/ui/button';
import { formatApiErrorMessage } from '@/utils/apiError';
import { useRef, useState } from 'react';
import { toast } from 'sonner';

type Refetch = (options?: { throwOnError?: boolean }) => unknown;

export default function ClassRegisterButton({ refetch }: { refetch: Refetch }) {
   const fileRef = useRef<HTMLInputElement>(null);
   const [pendingFile, setPendingFile] = useState<File | null>(null);
   const [isUploading, setIsUploading] = useState(false);

   const resetFileInput = () => {
      if (fileRef.current) {
         fileRef.current.value = '';
      }
   };

   const handleChange = (event: React.ChangeEvent<HTMLInputElement>) => {
      event.preventDefault();

      const file = event.target.files?.[0];
      if (!file) return;

      setPendingFile(file);
   };

   const handleConfirmUpload = async () => {
      if (!pendingFile) return;

      const file = pendingFile;
      setPendingFile(null);
      setIsUploading(true);

      try {
         const formData = new FormData();
         formData.append('file', file);

         await importCourses(formData);
         toast.success('수업 목록을 성공적으로 불러왔습니다.');

         try {
            await refetch({ throwOnError: true });
         } catch {
            toast.error('수업 목록 갱신에 실패했습니다. 새로고침해 주세요.');
         }
      } catch (error) {
         toast.error(formatApiErrorMessage(error, '수업 목록 업로드에 실패했습니다.'));
      } finally {
         setIsUploading(false);
         resetFileInput();
      }
   };

   const handleDialogOpenChange = (open: boolean) => {
      if (!open) {
         setPendingFile(null);
         resetFileInput();
      }
   };

   const handleClick = () => {
      if (!fileRef.current) return;
      fileRef.current.click();
   };

   return (
      <>
         <input
            type="file"
            ref={fileRef}
            hidden
            accept=".csv,text/csv,application/vnd.ms-excel"
            onChange={handleChange}
         />
         <Button type="button" onClick={handleClick} disabled={isUploading}>
            수업 목록 불러오기
         </Button>
         <ConfirmDialog
            open={pendingFile !== null}
            onOpenChange={handleDialogOpenChange}
            title="수업 목록 등록"
            description="예시 행을 삭제했는지 확인했습니다. 해당 파일을 등록하시겠습니까?"
            confirmText="등록"
            isPending={isUploading}
            onConfirm={handleConfirmUpload}
         />
      </>
   );
}
