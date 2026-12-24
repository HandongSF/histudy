import { EditorContent, useEditor, Editor } from '@tiptap/react';
import { useEffect, useRef } from 'react';
import Document from '@tiptap/extension-document';
import Paragraph from '@tiptap/extension-paragraph';
import Text from '@tiptap/extension-text';
import History from '@tiptap/extension-history';
import HardBreak from '@tiptap/extension-hard-break';
import BulletList from '@tiptap/extension-bullet-list';
import OrderedList from '@tiptap/extension-ordered-list';
import ListItem from '@tiptap/extension-list-item';
import Blockquote from '@tiptap/extension-blockquote';
import Bold from '@tiptap/extension-bold';
import Italic from '@tiptap/extension-italic';
import Strike from '@tiptap/extension-strike';
import CodeBlock from '@tiptap/extension-code-block';
import Heading from '@tiptap/extension-heading';
import Underline from '@tiptap/extension-underline';
import TextAlign from '@tiptap/extension-text-align';
import Superscript from '@tiptap/extension-superscript';
import SubScript from '@tiptap/extension-subscript';
import Highlight from '@tiptap/extension-highlight';

import {
   Bold as BoldIcon,
   Italic as ItalicIcon,
   Underline as UnderlineIcon,
   Strikethrough,
   Highlighter,
   Code,
   Heading1,
   Heading2,
   Heading3,
   Heading4,
   Quote,
   List,
   ListOrdered,
   Undo,
   Redo,
   AlignLeft,
   AlignCenter,
   AlignJustify,
   AlignRight,
} from 'lucide-react';
import { Button } from '@/components/ui/button';

interface TiptapEditorProps {
   content: string;
   onUpdate: (html: string) => void;
   describedBy?: string;
}

const MenuBar = ({ editor }: { editor: Editor }) => {
   if (!editor) {
      return null;
   }

   return (
      <div role="toolbar" aria-label="텍스트 서식 도구" className="flex flex-wrap items-center gap-1 border-b p-2">
         <div className="flex items-center gap-1">
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="굵게"
               aria-pressed={editor.isActive('bold')}
               onClick={() => editor.chain().focus().toggleBold().run()}
               disabled={!editor.can().chain().focus().toggleBold().run()}
               className={editor.isActive('bold') ? 'bg-accent' : ''}
            >
               <BoldIcon aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="기울임"
               aria-pressed={editor.isActive('italic')}
               onClick={() => editor.chain().focus().toggleItalic().run()}
               disabled={!editor.can().chain().focus().toggleItalic().run()}
               className={editor.isActive('italic') ? 'bg-accent' : ''}
            >
               <ItalicIcon aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="밑줄"
               aria-pressed={editor.isActive('underline')}
               onClick={() => editor.chain().focus().toggleUnderline().run()}
               disabled={!editor.can().chain().focus().toggleUnderline().run()}
               className={editor.isActive('underline') ? 'bg-accent' : ''}
            >
               <UnderlineIcon aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="취소선"
               aria-pressed={editor.isActive('strike')}
               onClick={() => editor.chain().focus().toggleStrike().run()}
               disabled={!editor.can().chain().focus().toggleStrike().run()}
               className={editor.isActive('strike') ? 'bg-accent' : ''}
            >
               <Strikethrough aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="형광펜"
               aria-pressed={editor.isActive('highlight')}
               onClick={() => editor.chain().focus().toggleHighlight().run()}
               disabled={!editor.can().chain().focus().toggleHighlight().run()}
               className={editor.isActive('highlight') ? 'bg-accent' : ''}
            >
               <Highlighter aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="코드 블록"
               aria-pressed={editor.isActive('codeBlock')}
               onClick={() => editor.chain().focus().toggleCodeBlock().run()}
               disabled={!editor.can().chain().focus().toggleCodeBlock().run()}
               className={editor.isActive('codeBlock') ? 'bg-accent' : ''}
            >
               <Code aria-hidden="true" className="h-4 w-4" />
            </Button>
         </div>

         <div className="flex items-center gap-1">
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="제목 1"
               aria-pressed={editor.isActive('heading', { level: 1 })}
               onClick={() => editor.chain().focus().toggleHeading({ level: 1 }).run()}
               className={editor.isActive('heading', { level: 1 }) ? 'bg-accent' : ''}
            >
               <Heading1 aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="제목 2"
               aria-pressed={editor.isActive('heading', { level: 2 })}
               onClick={() => editor.chain().focus().toggleHeading({ level: 2 }).run()}
               className={editor.isActive('heading', { level: 2 }) ? 'bg-accent' : ''}
            >
               <Heading2 aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="제목 3"
               aria-pressed={editor.isActive('heading', { level: 3 })}
               onClick={() => editor.chain().focus().toggleHeading({ level: 3 }).run()}
               className={editor.isActive('heading', { level: 3 }) ? 'bg-accent' : ''}
            >
               <Heading3 aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="제목 4"
               aria-pressed={editor.isActive('heading', { level: 4 })}
               onClick={() => editor.chain().focus().toggleHeading({ level: 4 }).run()}
               className={editor.isActive('heading', { level: 4 }) ? 'bg-accent' : ''}
            >
               <Heading4 aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="인용구"
               aria-pressed={editor.isActive('blockquote')}
               onClick={() => editor.chain().focus().toggleBlockquote().run()}
               className={editor.isActive('blockquote') ? 'bg-accent' : ''}
            >
               <Quote aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="글머리 기호 목록"
               aria-pressed={editor.isActive('bulletList')}
               onClick={() => editor.chain().focus().toggleBulletList().run()}
               className={editor.isActive('bulletList') ? 'bg-accent' : ''}
            >
               <List aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="번호 매기기 목록"
               aria-pressed={editor.isActive('orderedList')}
               onClick={() => editor.chain().focus().toggleOrderedList().run()}
               className={editor.isActive('orderedList') ? 'bg-accent' : ''}
            >
               <ListOrdered aria-hidden="true" className="h-4 w-4" />
            </Button>
         </div>

         <div className="flex items-center gap-1">
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="위 첨자"
               aria-pressed={editor.isActive('superscript')}
               onClick={() => editor.chain().focus().toggleSuperscript().run()}
               className={editor.isActive('superscript') ? 'bg-accent' : ''}
            >
               <span className="text-xs">sup</span>
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="아래 첨자"
               aria-pressed={editor.isActive('subscript')}
               onClick={() => editor.chain().focus().toggleSubscript().run()}
               className={editor.isActive('subscript') ? 'bg-accent' : ''}
            >
               <span className="text-xs">sub</span>
            </Button>
         </div>

         <div className="flex items-center gap-1">
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="왼쪽 정렬"
               aria-pressed={editor.isActive({ textAlign: 'left' })}
               onClick={() => editor.chain().focus().setTextAlign('left').run()}
               className={editor.isActive({ textAlign: 'left' }) ? 'bg-accent' : ''}
            >
               <AlignLeft aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="가운데 정렬"
               aria-pressed={editor.isActive({ textAlign: 'center' })}
               onClick={() => editor.chain().focus().setTextAlign('center').run()}
               className={editor.isActive({ textAlign: 'center' }) ? 'bg-accent' : ''}
            >
               <AlignCenter aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="오른쪽 정렬"
               aria-pressed={editor.isActive({ textAlign: 'right' })}
               onClick={() => editor.chain().focus().setTextAlign('right').run()}
               className={editor.isActive({ textAlign: 'right' }) ? 'bg-accent' : ''}
            >
               <AlignRight aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="양쪽 정렬"
               aria-pressed={editor.isActive({ textAlign: 'justify' })}
               onClick={() => editor.chain().focus().setTextAlign('justify').run()}
               className={editor.isActive({ textAlign: 'justify' }) ? 'bg-accent' : ''}
            >
               <AlignJustify aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="실행 취소"
               onClick={() => editor.chain().focus().undo().run()}
               disabled={!editor.can().chain().focus().undo().run()}
            >
               <Undo aria-hidden="true" className="h-4 w-4" />
            </Button>
            <Button
               type="button"
               size="icon"
               variant="ghost"
               aria-label="다시 실행"
               onClick={() => editor.chain().focus().redo().run()}
               disabled={!editor.can().chain().focus().redo().run()}
            >
               <Redo aria-hidden="true" className="h-4 w-4" />
            </Button>
         </div>
      </div>
   );
};

// Hooks live in the inner component so the early return never changes the hook order.
export function TiptapEditor({ content, ...props }: TiptapEditorProps) {
   if (content === undefined) return null;
   return <LoadedTiptapEditor content={content} {...props} />;
}

const syncContent = (editor: Editor, nextContent: string) => {
   const currentContent = editor.getHTML();
   const normalizedCurrentContent = !currentContent || currentContent === '<p></p>' ? '' : currentContent;
   const normalizedNextContent = nextContent || '';

   if (normalizedCurrentContent !== normalizedNextContent) {
      editor.commands.setContent(nextContent, { emitUpdate: false });
   }
};

function LoadedTiptapEditor({ content, onUpdate, describedBy }: TiptapEditorProps) {
   const pendingContentRef = useRef<string | null>(null);
   const editorAttributes = {
      class: 'prose dark:prose-invert max-h-[400px] overflow-y-auto px-3 py-2 min-h-[200px] !outline-none !ring-0 !ring-offset-0',
      style: '--ring: transparent; --border: transparent;',
      'aria-label': '보고서 내용',
      ...(describedBy ? { 'aria-describedby': describedBy } : {}),
   };

   const editor = useEditor({
      extensions: [
         Document,
         Paragraph,
         Text,
         History,
         HardBreak,
         Heading.configure({ levels: [1, 2, 3, 4] }),
         Blockquote,
         Bold,
         Italic,
         Strike,
         CodeBlock,
         Underline,
         Superscript,
         SubScript,
         Highlight,
         TextAlign.configure({ types: ['heading', 'paragraph'] }),
         BulletList,
         OrderedList,
         ListItem,
      ],
      content,
      onUpdate: ({ editor }) => {
         onUpdate(editor.getHTML());
      },
      editorProps: {
         attributes: editorAttributes,
      },
   });

   useEffect(() => {
      if (!editor) {
         return;
      }

      if (editor.isFocused) {
         pendingContentRef.current = content;
         return;
      }

      syncContent(editor, content);
   }, [content, editor]);

   useEffect(() => {
      if (!editor) {
         return;
      }

      const handleBlur = () => {
         if (pendingContentRef.current === null) {
            return;
         }

         syncContent(editor, pendingContentRef.current);
         pendingContentRef.current = null;
      };

      editor.on('blur', handleBlur);

      return () => {
         editor.off('blur', handleBlur);
      };
   }, [editor]);

   return (
      <div className="tiptap-editor border rounded-md">
         <MenuBar editor={editor} />
         <EditorContent
            content={content}
            editor={editor}
            className="max-h-[400px] overflow-y-auto px-3 py-2 min-h-[200px]"
            style={{ outline: 'none', boxShadow: 'none', border: 'none' }}
         />
      </div>
   );
}
