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

// TipTap TextAlign은 정렬을 인라인 style로 저장합니다. style 전체를 허용하지 않고,
// 허용된 text-align 값만 Tailwind 클래스로 바꿔 정화 후에도 정렬이 남게 합니다.
// Tailwind가 클래스를 생성하도록 클래스 이름은 문자열 리터럴로 둡니다.
const TEXT_ALIGN_CLASSES: Record<string, string> = {
   left: 'text-left',
   center: 'text-center',
   right: 'text-right',
   justify: 'text-justify',
};

const TEXT_ALIGN_TARGETS = 'p[style], h1[style], h2[style], h3[style], h4[style], h5[style], h6[style]';

function convertTextAlignToClass(html: string): string {
   // template은 비활성 문서에서 파싱하므로 스크립트 실행이나 리소스 로드가 일어나지 않습니다.
   const template = document.createElement('template');
   template.innerHTML = html;
   for (const node of template.content.querySelectorAll<HTMLElement>(TEXT_ALIGN_TARGETS)) {
      const alignClass = TEXT_ALIGN_CLASSES[node.style.textAlign];
      if (alignClass) node.classList.add(alignClass);
      node.removeAttribute('style');
   }
   return template.innerHTML;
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

   const prepared = convertTextAlignToClass(html);

   if ('setHTML' in Element.prototype) {
      (el as ElementWithSetHTML).setHTML(prepared, {
         sanitizer: {
            elements: ALLOWED_HTML_ELEMENTS,
            attributes: ALLOWED_HTML_ATTRIBUTES,
         },
      });
   } else {
      const DOMPurify = await loadDOMPurify();
      el.innerHTML = DOMPurify.sanitize(prepared, {
         ALLOWED_TAGS: [...ALLOWED_HTML_ELEMENTS, '#text'],
         ALLOWED_ATTR: ALLOWED_HTML_ATTRIBUTES,
         ALLOW_ARIA_ATTR: false,
         ALLOW_DATA_ATTR: false,
         KEEP_CONTENT: false,
      });
   }

   hardenExternalLinks(el);
}
