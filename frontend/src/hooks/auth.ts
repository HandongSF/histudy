import { paths } from '@/const/paths';
import { Role } from '@/interface/role';
import { useQueryClient } from 'react-query';
import { useNavigate } from 'react-router-dom';
import { roleState } from 'src/store/HISAtom';
import { useSetHiState } from './HIState';

export function useAuth() {
   const setRole = useSetHiState(roleState);
   const navigate = useNavigate();
   const queryClient = useQueryClient();

   return {
      logout: () => {
         localStorage.removeItem('accessToken');
         localStorage.removeItem('refreshToken');
         setRole('NONUSER');
         queryClient.removeQueries(['authImage']);
         queryClient.removeQueries(['AllTeamRanks', true]);
         void queryClient.invalidateQueries(['AllTeamRanks']);

         navigate(paths.root);
      },
      login: (accessToken: string, refreshToken: string, role: Role) => {
         localStorage.setItem('accessToken', accessToken);
         localStorage.setItem('refreshToken', refreshToken);
         setRole(role);
         void queryClient.invalidateQueries(['AllTeamRanks']);
      },
   };
}
