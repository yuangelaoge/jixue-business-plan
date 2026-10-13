import { App as AntdApp, Alert, Button, Empty, Form, Input, Space, Tag, Typography } from 'antd';
import { useNavigate, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { studentApi } from '@/api/student.api';
import { ValidationPageSkeleton } from '@/components/skeletons/PageSkeletons';
import { SubmissionState, ValidationType } from '@/types/enums';

const { Title, Paragraph, Text } = Typography;

export default function Validation() {
  const { submissionId = '' } = useParams();
  const nav = useNavigate();
  const { message } = AntdApp.useApp();
  const qc = useQueryClient();
  const { data: tasks = [], isLoading, error, refetch } = useQuery({
    queryKey: ['validation', submissionId],
    queryFn: () => studentApi.listValidation(submissionId),
    enabled: !!submissionId,
    refetchInterval: 5000,
  });
  const submissionQuery = useQuery({
    queryKey: ['submission', submissionId],
    queryFn: () => studentApi.getSubmission(submissionId),
    enabled: !!submissionId,
    refetchInterval: 5000,
  });
  const submission = submissionQuery.data?.submission;
  const canAnswer = !!submission && submission.analyzeStatus === 'DONE' &&
    (submission.state === SubmissionState.UNDER_REVIEW || submission.state === SubmissionState.VALIDATION_REQUIRED);

  const answer = useMutation({
    mutationFn: (args: { id: string; body: { answerType: ValidationType; content: string } }) =>
      studentApi.answerValidation(args.id, args.body),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['validation', submissionId] });
      qc.invalidateQueries({ queryKey: ['student-tasks'] });
      qc.invalidateQueries({ queryKey: ['student-dashboard'] });
      qc.invalidateQueries({ queryKey: ['student-courses'] });
      qc.invalidateQueries({ queryKey: ['submission', submissionId] });
      message.success('补充说明已提交，最终结果仍由教师复核');
    },
    onError: (error: Error) => message.error(error.message || '补充说明提交失败，请重试'),
  });

  const loadError = error || submissionQuery.error;
  if (loadError) return <Alert type="error" showIcon message="补充说明加载失败" description={loadError.message} action={<Button onClick={() => { void refetch(); void submissionQuery.refetch(); }}>重试</Button>} />;
  if (isLoading || submissionQuery.isLoading) {
    return <ValidationPageSkeleton />;
  }

  return (
    <div style={{ maxWidth: 900, margin: '0 auto' }}>
      <Title level={3}>写作过程补充说明</Title>
      <Text type="secondary">
        这不会阻塞教师继续复核，但你的说明会影响系统是否保留这条“风格突变”风险。
      </Text>

      <div style={{ marginTop: 10, marginBottom: 8 }}>
        <Button onClick={() => nav('/s')}>返回首页</Button>
      </div>

      <Alert
        type="info"
        showIcon
        style={{ margin: '18px 0' }}
        message="请围绕片段本身说明三件事：这段想表达什么、为什么会出现在这里、以及它是如何形成的。"
      />

      {!tasks.length ? (
        <div className="jx-card">
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="当前没有待补充说明的问题" />
        </div>
      ) : null}

      {!canAnswer && tasks.some((task) => task.status === 'PENDING') && <Alert type="warning" showIcon message="当前稿件状态不允许提交补充说明，可返回工作台查看最新状态。" style={{ marginBottom: 16 }} />}
      <Space direction="vertical" size={16} style={{ width: '100%' }}>
        {tasks.map((task) => (
          <div key={task.id} className="jx-card">
            <Space wrap>
              <Tag color={task.status === 'PENDING' ? 'gold' : 'blue'}>
                {task.status === 'PENDING' ? '待补充说明' : '已提交'}
              </Tag>
              {task.status === 'ANSWERED' && task.evaluatedAt && task.passed != null ? (
                <Tag color={task.passed ? 'green' : 'orange'}>
                  {task.passed ? '说明有效' : '风险保留'}
                </Tag>
              ) : null}
            </Space>

            <Paragraph style={{ margin: '10px 0 4px', color: 'var(--text-muted)', fontSize: 12.5 }}>
              参考片段
            </Paragraph>
            <div
              style={{
                background: 'var(--bg)',
                padding: 12,
                borderRadius: 8,
                borderLeft: '3px solid var(--danger)',
                fontSize: 13.5,
                lineHeight: 1.7,
                color: '#334155',
                whiteSpace: 'pre-wrap',
              }}
            >
              {task.originalText}
            </div>

            <Paragraph style={{ margin: '14px 0 8px' }}>
              <Text strong>问题：</Text> {task.description}
            </Paragraph>

            {task.status === 'PENDING' ? (
              <Form
                layout="vertical"
                disabled={!canAnswer || answer.isPending || (!!task.deadline && new Date(task.deadline).getTime() <= Date.now())}
                onFinish={(values) =>
                  answer.mutate({
                    id: task.id,
                    body: { answerType: task.type || ValidationType.EXPLAIN, content: values.content.trim() },
                  })
                }
              >
                <Form.Item
                  name="content"
                  label="你的补充说明"
                  rules={[
                    { required: true, whitespace: true, message: '请先填写补充说明' },
                    { min: 30, message: '请至少写 30 个字，避免过于简短' },
                  ]}
                >
                  <Input.TextArea
                    rows={6}
                    placeholder="请说明这段想表达什么、为什么会出现在这里，以及它是如何形成的。"
                  />
                </Form.Item>
                <Space>
                  <Button type="primary" htmlType="submit" loading={answer.isPending}>
                    提交说明
                  </Button>
                  <Button onClick={() => nav(-1)}>稍后再答</Button>
                </Space>
              </Form>
            ) : (
              <div
                style={{
                  marginTop: 12,
                  padding: 14,
                  borderRadius: 10,
                  background: task.passed ? 'var(--success-soft)' : 'rgba(245, 158, 11, 0.12)',
                  border: task.passed
                    ? '1px solid rgba(5, 150, 105, 0.18)'
                    : '1px solid rgba(217, 119, 6, 0.2)',
                }}
              >
                <Paragraph
                  style={{
                    margin: 0,
                    fontSize: 12.5,
                    color: task.passed ? 'var(--success)' : '#B45309',
                  }}
                >
                  <Text strong style={{ color: task.passed ? 'var(--success)' : '#B45309' }}>
                    {!task.evaluatedAt ? '说明已记录，等待评估' : task.passed ? '补充说明有效' : '补充说明已记录'}
                  </Text>
                </Paragraph>
                <Paragraph
                  style={{
                    margin: '8px 0 0',
                    color: task.passed ? '#14532D' : '#92400E',
                    whiteSpace: 'pre-wrap',
                  }}
                >
                  {task.answerContent || '已完成补充说明'}
                </Paragraph>
                {task.similarity != null || task.keywordHit != null || task.reason ? (
                  <div
                    style={{
                      marginTop: 10,
                      paddingTop: 10,
                      borderTop: '1px solid var(--border-soft)',
                      display: 'grid',
                      gap: 4,
                      fontSize: 12.5,
                    }}
                  >
                    {task.similarity != null ? (
                      <MetaRow label="相关度" value={Number(task.similarity).toFixed(2)} />
                    ) : null}
                    {task.keywordHit != null ? (
                      <MetaRow label="要点覆盖" value={`${Math.round(Number(task.keywordHit) * 100)}%`} />
                    ) : null}
                    {task.reason ? <MetaRow label="结果" value={task.reason} /> : null}
                  </div>
                ) : null}
              </div>
            )}
          </div>
        ))}
      </Space>
    </div>
  );
}

function MetaRow({ label, value }: { label: string; value: string }) {
  return (
    <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12 }}>
      <Text type="secondary">{label}</Text>
      <Text>{value}</Text>
    </div>
  );
}
