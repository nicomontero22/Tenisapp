// Verificación en dos pasos (TOTP): el QR entra en el generador propio, el login con segundo paso
// y el alta del encargado, con un Firebase de mentira.
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { empezarAlta, resolverIngreso, terminarAlta, uriDelSecreto } from '../dobleVerificacion';
import { generarQR } from '../../features/panel/qr';
import ActivarDobleVerificacion from '../ActivarDobleVerificacion';

const secreto = { secretKey: 'JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP', hashingAlgorithm: 'SHA1', codeLength: 6, codeIntervalSeconds: 30 };

function firebaseFalso({ pideLoginReciente = false } = {}) {
  const enroll = jest.fn(async () => {});
  let sesiones = 0;
  const m = {
    multiFactor: jest.fn(() => ({
      getSession: jest.fn(async () => {
        sesiones += 1;
        if (pideLoginReciente && sesiones === 1) throw Object.assign(new Error('viejo'), { code: 'auth/requires-recent-login' });
        return 'sesion';
      }),
      enroll,
    })),
    reauthenticateWithPopup: jest.fn(async () => {}),
    getMultiFactorResolver: jest.fn(() => ({
      hints: [{ factorId: 'phone', uid: 'tel' }, { factorId: 'totp', uid: 'app-1' }],
      resolveSignIn: jest.fn(async () => {}),
    })),
    TotpMultiFactorGenerator: {
      FACTOR_ID: 'totp',
      generateSecret: jest.fn(async () => secreto),
      assertionForEnrollment: jest.fn((s, c) => ({ alta: c })),
      assertionForSignIn: jest.fn((uid, c) => ({ uid, c })),
    },
  };
  return { f: { auth: { currentUser: { uid: 'u1' } }, proveedor: {}, m }, enroll };
}

test('el texto del QR es corto y entra en el generador propio', () => {
  const uri = uriDelSecreto(secreto);
  expect(uri).toBe('otpauth://totp/TenisReserve?secret=JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP&issuer=TenisReserve');
  expect(() => generarQR(uri)).not.toThrow();
  expect(uriDelSecreto({ ...secreto, codeLength: 8, hashingAlgorithm: 'sha256' })).toContain('&algorithm=SHA256&digits=8');
});

test('el alta vuelve a confirmar la cuenta si el login es viejo y enrola con el código', async () => {
  const { f, enroll } = firebaseFalso({ pideLoginReciente: true });
  const alta = await empezarAlta(f);
  expect(f.m.reauthenticateWithPopup).toHaveBeenCalled();
  expect(alta.clave).toBe(secreto.secretKey);
  await terminarAlta(f, alta.secreto, '123456');
  expect(enroll).toHaveBeenCalledWith({ alta: '123456' }, 'App de autenticación');
});

test('al entrar usa la app de autenticación de la cuenta', async () => {
  const { f } = firebaseFalso();
  await resolverIngreso(f, { code: 'auth/multi-factor-auth-required' }, '654321');
  expect(f.m.TotpMultiFactorGenerator.assertionForSignIn).toHaveBeenCalledWith('app-1', '654321');
  const resolver = f.m.getMultiFactorResolver.mock.results[0].value;
  expect(resolver.resolveSignIn).toHaveBeenCalledWith({ uid: 'app-1', c: '654321' });
});

test('la pantalla de alta muestra el QR, pide 6 números y avisa si el código no sirve', async () => {
  const auth = {
    empezarDobleVerificacion: jest.fn(async () => ({ success: true, secreto, uri: uriDelSecreto(secreto), clave: secreto.secretKey })),
    terminarDobleVerificacion: jest.fn()
      .mockResolvedValueOnce({ success: false, error: 'Ese código no es correcto o ya venció.' })
      .mockResolvedValueOnce({ success: true }),
  };
  render(<ActivarDobleVerificacion auth={auth} />);
  fireEvent.click(screen.getByRole('button', { name: 'Empezar' }));
  expect(await screen.findByRole('img', { name: /qr para tu app/i })).toBeInTheDocument();
  expect(screen.getByText(secreto.secretKey)).toBeInTheDocument();

  const campo = screen.getByLabelText(/código de tu app/i);
  fireEvent.change(campo, { target: { value: '12' } });
  fireEvent.click(screen.getByRole('button', { name: 'Activar' }));
  expect(await screen.findByText('El código tiene 6 números.')).toBeInTheDocument();
  expect(auth.terminarDobleVerificacion).not.toHaveBeenCalled();

  fireEvent.change(campo, { target: { value: '123 456' } });
  fireEvent.click(screen.getByRole('button', { name: 'Activar' }));
  expect(await screen.findByText(/no es correcto/)).toBeInTheDocument();
  fireEvent.click(screen.getByRole('button', { name: 'Activar' }));
  await waitFor(() => expect(auth.terminarDobleVerificacion).toHaveBeenLastCalledWith(secreto, '123456'));
});
