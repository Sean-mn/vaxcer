import { existsSync } from 'node:fs'
import { readFile, writeFile } from 'node:fs/promises'
import { join } from 'node:path'
import { parse, postprocess, preprocess } from 'micromark'
import type { SiteConfig } from 'vitepress'

function resolveLinks(markdown: string, pageUrl: URL, siteUrl: URL): string {
  const tokens = postprocess(parse().document().write(preprocess()(markdown, undefined, true)))
  let result = ''
  let offset = 0
  for (const [event, token] of tokens) {
    if (event !== 'enter') continue
    if (token.type !== 'resourceDestinationString' && token.type !== 'definitionDestinationString') continue
    const { start, end } = token
    const href = markdown.slice(start.offset, end.offset)
    if (/^(?:[a-z][a-z\d+.-]*:|\/\/)/i.test(href)) continue
    const target = href.startsWith('/') && !href.startsWith(siteUrl.pathname)
      ? new URL(href.slice(1), siteUrl)
      : new URL(href, pageUrl)
    result += markdown.slice(offset, start.offset) + target.href
    offset = end.offset
  }
  return result + markdown.slice(offset)
}

export async function resolveExportedMarkdownLinks(config: SiteConfig, origin: string) {
  const siteUrl = new URL(config.site.base, origin)
  const bundlePath = join(config.outDir, 'llms-full.txt')
  let bundle = await readFile(bundlePath, 'utf8')
  for (const page of config.pages) {
    // The exporter writes nested index.md pages as sibling .md files and can omit pages.
    const path = join(config.outDir, page.replace(/\/index\.md$/, '.md'))
    if (!existsSync(path)) continue
    const markdown = await readFile(path, 'utf8')
    const pageUrl = new URL(page.replace(/\/index\.md$/, '/').replace(/\.md$/, ''), siteUrl)
    const linked = resolveLinks(markdown, pageUrl, siteUrl)
    if (linked === markdown) continue
    await writeFile(path, linked)
    bundle = bundle.replace(markdown, () => linked)
  }
  await writeFile(bundlePath, bundle)
}
