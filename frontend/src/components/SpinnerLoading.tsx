export default function SpinnerLoading() {
   return (
      <div role="status" className="flex items-center justify-center w-full">
         <span className="sr-only">불러오는 중...</span>
         <div
            aria-hidden="true"
            className="h-8 w-8 animate-spin motion-reduce:animate-[spin_6s_linear_infinite] rounded-full border-2 border-gray-400 border-r-transparent"
         />
      </div>
   );
}
