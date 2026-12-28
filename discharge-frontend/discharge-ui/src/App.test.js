import { render, screen } from '@testing-library/react';
import App from './App';

test('renders the application shell with upload form and assistant', () => {
  render(<App />);
  expect(screen.getByText(/Smart Discharge Summary/i)).toBeInTheDocument();
  expect(screen.getByText(/Upload & Generate/i)).toBeInTheDocument();
  expect(screen.getByText(/Medical Assistant/i)).toBeInTheDocument();
});
