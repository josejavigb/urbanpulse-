type Props = { size?: number }

export function BrandLogo({ size = 28 }: Props) {
  return <img src={`${import.meta.env.BASE_URL}favicon.svg`} alt="" width={size} height={size} />
}
