import type { CapacitorConfig } from '@capacitor/cli'

const config: CapacitorConfig = {
  appId: 'com.dayline.app',
  appName: 'dayline',
  webDir: 'dist',
  server: {
    // Android WebView 使用 https 源，保证与生产 HTTPS API 的混合内容策略一致。
    androidScheme: 'https',
  },
}

export default config
