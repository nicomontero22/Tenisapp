import { render, screen } from '@testing-library/react';
import App from './App';

beforeEach(() => {
  localStorage.clear();
});

test('sin sesión muestra la pantalla de login', async () => {
  render(<App />);
  expect(
    await screen.findByRole('heading', { name: /iniciar sesión/i })
  ).toBeInTheDocument();
});
