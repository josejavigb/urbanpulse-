// Iconos en trazo de 2 px, sin emojis (guía visual)
type Props = { size?: number }

const base = (size: number) => ({
  width: size, height: size, viewBox: '0 0 24 24', fill: 'none', stroke: 'currentColor',
  strokeWidth: 2, strokeLinecap: 'round' as const, strokeLinejoin: 'round' as const, 'aria-hidden': true,
})

export const PulseIcon = ({ size = 28 }: Props) => <svg {...base(size)}><path d="M2 12h4l3-7 4 14 3-7h6" /></svg>
export const BackIcon = ({ size = 24 }: Props) => <svg {...base(size)}><path d="M15 5l-7 7 7 7" /></svg>
export const ListIcon = ({ size = 24 }: Props) => <svg {...base(size)}><path d="M4 7h16M4 12h16M4 17h10" /></svg>
export const PlusIcon = ({ size = 24 }: Props) => <svg {...base(size)}><path d="M12 5v14M5 12h14" /></svg>
export const BellIcon = ({ size = 24 }: Props) => <svg {...base(size)}><path d="M6 16V11a6 6 0 1 1 12 0v5l2 2H4l2-2zM10 20a2 2 0 0 0 4 0" /></svg>
export const UserIcon = ({ size = 24 }: Props) => <svg {...base(size)}><circle cx="12" cy="8" r="4" /><path d="M4 21a8 8 0 0 1 16 0" /></svg>
export const SettingsIcon = ({ size = 24 }: Props) => <svg {...base(size)}><path d="M4 6h10M18 6h2M4 12h4M12 12h8M4 18h12M20 18h0" /><circle cx="16" cy="6" r="2" /><circle cx="10" cy="12" r="2" /><circle cx="18" cy="18" r="2" /></svg>
export const MapIcon = ({ size = 24 }: Props) => <svg {...base(size)}><path d="M3 6l6-2 6 2 6-2v14l-6 2-6-2-6 2zM9 4v14M15 6v14" /></svg>
