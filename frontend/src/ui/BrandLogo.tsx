import mark from './brand-mark.svg'
import './ui.css'

export function BrandLogo() {
  return (
    <span className="up-brand">
      <img src={mark} width={32} height={32} alt="" />
      UrbanPulse
    </span>
  )
}
