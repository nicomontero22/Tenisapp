import { render, screen } from '@testing-library/react';
import App from './App';

beforeEach(() => {
  localStorage.clear();
});

test('sin sesión muestra la pantalla para entrar con Google', async () => {
  render(<App />);
  expect(await screen.findByRole('heading', { name: /prendé la luz/i })).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /seguir con google/i })).toBeInTheDocument();
});
