import { defineConfig } from 'vitepress'

export default defineConfig({
  title: 'AvaloniaStudio',
  description: 'WYSIWYG AXAML Designer User Guide for JetBrains Rider',
  base: '/AvaloniaStudio/',
  lastUpdated: true,
  cleanUrls: true,

  head: [
    ['meta', { name: 'theme-color', content: '#2764D6' }],
  ],

  themeConfig: {
    siteTitle: 'AvaloniaStudio Guide',

    search: {
      provider: 'local',
    },

    nav: [
      { text: 'User Guide', link: '/getting-started/installation' },
      { text: 'Shortcuts', link: '/reference/shortcuts' },
      { text: 'Samples', link: '/reference/samples' },
      { text: 'GitHub', link: 'https://github.com/chrizpro/AvaloniaStudio' },
    ],

    sidebar: [
      {
        text: 'Getting Started',
        items: [
          { text: 'User Guide Overview', link: '/' },
          { text: 'Installation & Setup', link: '/getting-started/installation' },
          { text: 'Workspace & Split Editor', link: '/getting-started/workspace' },
        ],
      },
      {
        text: 'Visual Layout & Canvas',
        items: [
          { text: 'Canvas Editing & Controls', link: '/guide/canvas-and-controls' },
          { text: 'Layout Tree & Hierarchy', link: '/guide/layout-tree' },
          { text: 'Grids, Panels & Alignment', link: '/guide/grids-and-alignment' },
          { text: 'Guides, Rulers & Snapping', link: '/guide/guides-and-snapping' },
        ],
      },
      {
        text: 'Properties, Styling & Data',
        items: [
          { text: 'Properties Inspector', link: '/guide/properties' },
          { text: 'Styles, Themes & Design Tokens', link: '/guide/styling-and-themes' },
          { text: 'Data Context, Bindings & Events', link: '/guide/data-and-events' },
        ],
      },
      {
        text: 'Animation & Motion',
        items: [
          { text: 'Timeline & Keyframe Recording', link: '/guide/timeline' },
          { text: 'Visual States & Transitions', link: '/guide/visual-states' },
        ],
      },
      {
        text: 'Import & AI Workflows',
        items: [
          { text: 'SVG & Figma Import', link: '/guide/svg-and-figma' },
          { text: 'Agent MCP Integration', link: '/guide/agent-mcp' },
        ],
      },
      {
        text: 'Reference',
        items: [
          { text: 'Keyboard Shortcuts', link: '/reference/shortcuts' },
          { text: 'Sample Views Walkthrough', link: '/reference/samples' },
          { text: 'Troubleshooting & Limitations', link: '/reference/troubleshooting' },
        ],
      },
    ],

    socialLinks: [
      { icon: 'github', link: 'https://github.com/chrizpro/AvaloniaStudio' },
    ],

    editLink: {
      pattern: 'https://github.com/chrizpro/AvaloniaStudio/edit/master/docs/:path',
      text: 'Edit this page on GitHub',
    },

    outline: {
      level: [2, 3],
    },

    footer: {
      message: 'AvaloniaStudio — WYSIWYG AXAML Designer for JetBrains Rider',
    },
  },
})
