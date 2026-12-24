const ALLOWED_HTML_ELEMENTS = [
   'p',
   'br',
   'h1',
   'h2',
   'h3',
   'h4',
   'h5',
   'h6',
   'blockquote',
   'strong',
   'b',
   'em',
   'i',
   'u',
   's',
   'del',
   'pre',
   'code',
   'sup',
   'sub',
   'mark',
   'ul',
   'ol',
   'li',
   'a',
];

const ALLOWED_HTML_ATTRIBUTES = ['href', 'target', 'rel', 'class'];

type ElementWithSetHTML = HTMLElement & {
   setHTML: (input: string, options?: { sanitizer?: { elements: string[]; attributes: string[] } }) => void;
};

let domPurifyPromise: Promise<typeof import('dompurify').default> | null = null;

function loadDOMPurify() {
   domPurifyPromise ??= import('dompurify').then((mod) => mod.default ?? mod);
   return domPurifyPromise;
}

function hardenExternalLinks(container: HTMLElement) {
   const links = container.querySelectorAll<HTMLAnchorElement>('a[target="_blank"]');
   for (const link of links) {
      const existing = new Set((link.getAttribute('rel') ?? '').split(/\s+/).filter(Boolean));
      existing.add('noopener');
      existing.add('noreferrer');
      link.setAttribute('rel', Array.from(existing).join(' '));
   }
}

export async function safeSetHTML(el: HTMLElement, html: string): Promise<void> {
   if (!html) {
      el.textContent = '';
      return;
   }

   if ('setHTML' in Element.prototype) {
      (el as ElementWithSetHTML).setHTML(html, {
         sanitizer: {
            elements: ALLOWED_HTML_ELEMENTS,
            attributes: ALLOWED_HTML_ATTRIBUTES,
         },
      });
   } else {
      const DOMPurify = await loadDOMPurify();
      el.innerHTML = DOMPurify.sanitize(html, {
         ALLOWED_TAGS: [...ALLOWED_HTML_ELEMENTS, '#text'],
         ALLOWED_ATTR: ALLOWED_HTML_ATTRIBUTES,
         ALLOW_ARIA_ATTR: false,
         ALLOW_DATA_ATTR: false,
         KEEP_CONTENT: false,
      });
   }

   hardenExternalLinks(el);
}
