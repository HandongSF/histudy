import axios from 'axios';
import axiosInstance from '../utils/axiosInstance';
import { Teams } from '../interface/teams';
import { BACKEND_BASE_URL } from '@/const/endpoints';

export const getPublicTeamsForRank = async (): Promise<Teams> => {
   const response = await axiosInstance.get(`/api/public/teams`);
   return response.data;
};

export const getAuthenticatedTeamsForRank = async (): Promise<Teams> => {
   const response = await axiosInstance.get(`/api/ranks`);
   return response.data;
};

export const getAllTeamsForRank = async (isLoggedIn = false): Promise<Teams> => {
   return isLoggedIn ? getAuthenticatedTeamsForRank() : getPublicTeamsForRank();
};

export const ImageUploadApi = async (reportIdOr: number | null, formData: FormData) => {
   const response = await axios.post(
      `${BACKEND_BASE_URL}/api/team/reports${reportIdOr === null ? '' : `/${reportIdOr}`}/image`,
      formData,
      {
         headers: {
            'Content-Type': 'multipart/form-data',
            Authorization: 'Bearer ' + localStorage.getItem('accessToken'),
         },
      },
   );
   return response;
};
