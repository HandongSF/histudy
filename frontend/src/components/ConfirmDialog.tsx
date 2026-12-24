import { Button } from '@/components/ui/button';
import {
   Dialog,
   DialogContent,
   DialogDescription,
   DialogFooter,
   DialogHeader,
   DialogTitle,
} from '@/components/ui/dialog';

interface ConfirmDialogProps {
   open: boolean;
   onOpenChange: (open: boolean) => void;
   title: string;
   description?: string;
   confirmText?: string;
   cancelText?: string;
   variant?: 'default' | 'destructive';
   isPending?: boolean;
   onConfirm: () => void | Promise<void>;
}

export function ConfirmDialog({
   open,
   onOpenChange,
   title,
   description,
   confirmText = '확인',
   cancelText = '취소',
   variant = 'default',
   isPending = false,
   onConfirm,
}: ConfirmDialogProps) {
   return (
      <Dialog open={open} onOpenChange={(nextOpen) => !isPending && onOpenChange(nextOpen)}>
         <DialogContent className="sm:max-w-[420px] overscroll-contain">
            <DialogHeader>
               <DialogTitle>{title}</DialogTitle>
               {description && <DialogDescription>{description}</DialogDescription>}
            </DialogHeader>
            <DialogFooter>
               <Button
                  type="button"
                  variant="outline"
                  onClick={() => onOpenChange(false)}
                  disabled={isPending}
                  autoFocus={variant === 'destructive'}
               >
                  {cancelText}
               </Button>
               <Button
                  type="button"
                  variant={variant === 'destructive' ? 'destructive' : 'default'}
                  onClick={() => void onConfirm()}
                  disabled={isPending}
               >
                  {confirmText}
               </Button>
            </DialogFooter>
         </DialogContent>
      </Dialog>
   );
}
