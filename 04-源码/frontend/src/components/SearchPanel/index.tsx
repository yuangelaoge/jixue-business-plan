import { App as AntdApp, Button, Input, Space, Tag, Typography } from 'antd';
import { SearchOutlined, EnterOutlined } from '@ant-design/icons';
import { useMutation } from '@tanstack/react-query';
import { useState, type MouseEvent as ReactMouseEvent } from 'react';
import { studentApi } from '@/api/student.api';
import type { SearchHit } from '@/types/domain';

const { Text } = Typography;

interface Props {
  submissionId: string;
  onCite: (hit: SearchHit) => void;
  readOnly?: boolean;
}

export function SearchPanel({ submissionId, onCite, readOnly = false }: Props) {
  const { message } = AntdApp.useApp();
  const [kw, setKw] = useState('');
  const [lastKeyword, setLastKeyword] = useState('');
  const [hits, setHits] = useState<SearchHit[]>([]);
  const [expandedId, setExpandedId] = useState<string | null>(null);
  const [docBodies, setDocBodies] = useState<Record<string, string>>({});
  const [hasSearched, setHasSearched] = useState(false);
  const preserveEditorSelection = (event: ReactMouseEvent<HTMLElement>) => {
    event.preventDefault();
  };

  const search = useMutation({
    mutationFn: async () => {
      const keyword = kw.trim();
      const result = await studentApi.search({ submissionId, keyword, page: 1, size: 20 });
      return { keyword, result };
    },
    onSuccess: ({ keyword, result }) => {
      setHits(result.records);
      setHasSearched(true);
      setLastKeyword(keyword);
    },
  });

  const fetchDoc = useMutation({
    mutationFn: (docId: string) => studentApi.searchDoc(docId, submissionId),
    onSuccess: (doc) => {
      setDocBodies((prev) => ({ ...prev, [doc.docId]: doc.body }));
      setExpandedId(doc.docId);
    },
  });

  const trackDocClick = (docId: string) => {
    void studentApi.searchClick({
      submissionId,
      keyword: lastKeyword || kw.trim(),
      docId,
    }).catch((error: Error) => message.error(error.message || '检索记录同步失败'));
  };

  const toggleExpand = async (hit: SearchHit) => {
    if (expandedId === hit.docId) {
      setExpandedId(null);
      return;
    }
    trackDocClick(hit.docId);
    if (docBodies[hit.docId]) {
      setExpandedId(hit.docId);
      return;
    }
    await fetchDoc.mutateAsync(hit.docId).catch(() => undefined);
  };

  return (
    <div>
      <Space.Compact style={{ width: '100%', marginBottom: 12 }}>
        <Input
          prefix={<SearchOutlined />}
          placeholder="搜索当前课程已上传的文档"
          value={kw}
          onChange={(event) => setKw(event.target.value)}
          onPressEnter={() => search.mutate()}
        />
        <Button type="primary" onClick={() => search.mutate()} loading={search.isPending}>搜索</Button>
      </Space.Compact>

      {hits.length === 0 ? (
        <Text type="secondary" style={{ fontSize: 12.5 }}>
          {hasSearched
            ? '未找到相关内容。这里仅搜索当前课程空间中已上传的 TXT 文档。'
            : '这里仅搜索当前课程空间中已上传的 TXT 文档。'}
        </Text>
      ) : (
        <div style={{ display: 'grid', gap: 10 }}>
          {hits.map((hit) => {
            const expanded = expandedId === hit.docId;
            return (
              <div
                key={`${hit.docId}-${hit.snippet}`}
                style={{
                  background: 'var(--bg)',
                  borderRadius: 10,
                  padding: 12,
                  border: '1px solid var(--border-soft)',
                }}
              >
                <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 4 }}>
                  <Text strong style={{ fontSize: 13 }}>{hit.title}</Text>
                  <Text type="secondary" style={{ fontSize: 11 }}>相关度 {hit.score.toFixed(2)}</Text>
                </div>
                <div style={{ fontSize: 12.5, color: 'var(--text-muted)', lineHeight: 1.6, whiteSpace: 'pre-wrap' }}>
                  {expanded ? (docBodies[hit.docId] || hit.snippet) : hit.snippet}
                </div>
                <Space style={{ marginTop: 8 }} size={6} wrap>
                  {hit.tags?.map((tag) => <Tag key={tag} bordered={false}>{tag}</Tag>)}
                  <Button
                    size="small"
                    type="link"
                    loading={fetchDoc.isPending && expandedId !== hit.docId}
                    onClick={() => void toggleExpand(hit)}
                  >
                    {expanded ? '收起' : '预览全文'}
                  </Button>
                  <Button
                    size="small"
                    icon={<EnterOutlined />}
                    disabled={readOnly}
                    onMouseDown={preserveEditorSelection}
                    onClick={() => {
                      trackDocClick(hit.docId);
                      onCite(hit);
                    }}
                  >
                    引用到正文
                  </Button>
                </Space>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}
