const compressedImageFile = async (file: File) => {
   const { default: imageCompression } = await import('browser-image-compression');
   const options = {
      maxSizeMB: 1,
      maxWidthOrHeight: 1920,
      useWebWorker: true,
   };
   return imageCompression(file, options);
};

export default compressedImageFile;
