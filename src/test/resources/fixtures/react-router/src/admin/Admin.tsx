import { Route, Routes } from 'react-router-dom';

export const Admin = () => (
  <Routes>
    <Route path="members" element={<Members />} />
  </Routes>
);
