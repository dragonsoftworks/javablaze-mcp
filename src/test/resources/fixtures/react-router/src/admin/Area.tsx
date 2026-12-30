import { Route, Routes } from 'react-router-dom';

export default function AreaHome() {
  return (
    <Routes>
      <Route index element={<Start />} />
      <Route path="/teams" element={<Guard feature="teams"><Teams icon={<Star />} /></Guard>} />
      <Route path="teams/:id" element={<Split><Left /><Right /></Split>} />
    </Routes>
  );
}
