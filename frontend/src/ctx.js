import { createContext } from 'react';

// Things every screen may need: who is logged in, navigation, toast messages, last known location.
export const Ctx = createContext(null);
