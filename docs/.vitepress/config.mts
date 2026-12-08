import { defineConfig } from 'vitepress'
import llmstxt from 'vitepress-plugin-llms'

export default defineConfig({
  lang: 'ko-KR',
  title: 'vaxcer',
  description: '어노테이션 컨트롤러와 생성자 주입으로 쓰는 Kotlin 코루틴, Netty 기반 논블로킹 웹 프레임워크',
  base: '/vaxcer/',
  head: [['link', { rel: 'icon', type: 'image/svg+xml', href: '/vaxcer/brand/vaxcer-icon.svg' }]],
  cleanUrls: true,
  lastUpdated: true,
  vite: {
    plugins: [llmstxt({ domain: 'https://vaxcer.github.io' })],
  },
  themeConfig: {
    logo: { src: '/brand/vaxcer-logo.svg', alt: 'vaxcer' },
    siteTitle: false,
    nav: [
      { text: '가이드', link: '/guide/getting-started' },
      { text: '설정 레퍼런스', link: '/reference/configuration' },
      { text: 'llms.txt', link: 'https://vaxcer.github.io/vaxcer/llms.txt' },
    ],
    sidebar: [
      {
        text: '시작',
        items: [
          { text: '시작하기', link: '/guide/getting-started' },
          { text: '실행 모델', link: '/guide/execution-model' },
        ],
      },
      {
        text: '웹',
        items: [
          { text: '컨트롤러', link: '/guide/controllers' },
          { text: '예외 처리와 검증', link: '/guide/errors' },
          { text: '필터, 인터셉터, CORS', link: '/guide/filters' },
          { text: '스트리밍', link: '/guide/streaming' },
          { text: 'HTTP 클라이언트', link: '/guide/http-client' },
        ],
      },
      {
        text: '애플리케이션',
        items: [
          { text: '의존성 주입', link: '/guide/di' },
          { text: '설정', link: '/guide/configuration' },
          {
            text: '데이터',
            link: '/guide/data',
            items: [
              { text: 'Redis', link: '/guide/redis' },
              { text: '메시징과 Kafka', link: '/guide/messaging' },
              { text: 'Kafka SQL projection', link: '/guide/kafka-projection' },
            ],
          },
          { text: 'Prometheus 메트릭', link: '/guide/metrics' },
          { text: '인증과 인가', link: '/guide/security' },
          { text: '테스트', link: '/guide/testing' },
        ],
      },
      {
        text: '빌드와 배포',
        items: [
          { text: 'KSP 코드 생성', link: '/guide/ksp' },
          { text: '네이티브 이미지', link: '/guide/native-image' },
        ],
      },
      {
        text: '참고',
        items: [
          { text: '설정 레퍼런스', link: '/reference/configuration' },
          { text: '벤치마크', link: '/reference/benchmarks' },
        ],
      },
    ],
    socialLinks: [{ icon: 'github', link: 'https://github.com/vaxcer/vaxcer' }],
    search: { provider: 'local' },
    outline: { label: '이 페이지', level: [2, 3] },
    docFooter: { prev: '이전', next: '다음' },
    lastUpdated: { text: '수정' },
    editLink: { pattern: 'https://github.com/vaxcer/vaxcer/edit/main/docs/:path', text: '이 페이지 수정' },
  },
})
