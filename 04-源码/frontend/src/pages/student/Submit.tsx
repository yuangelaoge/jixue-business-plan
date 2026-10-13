import { useEffect, useState } from 'react';
import {
  Alert,
  App as AntdApp,
  Button,
  Checkbox,
  Form,
  Input,
  Radio,
  Result,
  Slider,
  Space,
  Steps,
  Tooltip,
  Typography,
} from 'antd';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useNavigate, useParams } from 'react-router-dom';
import { studentApi } from '@/api/student.api';
import { SubmitPageSkeleton } from '@/components/skeletons/PageSkeletons';
import { AI_SCENE_LABEL } from '@/constants/copy';
import { AiScene } from '@/types/enums';
import { isWritingClosed } from '@/utils/taskAccess';
import { getSubmitAvailability } from '@/utils/submitAvailability';

const { Title, Paragraph, Text } = Typography;

const REFLECTION_QUESTIONS = [
  '本次写作里，你觉得最困难的部分是什么？',
  'AI 在哪个环节帮助最大？它具体帮你做了什么？',
  '如果再重写一次，你最想调整哪一部分？',
];

function getErrorMessage(error: unknown, fallback: string) {
  return error instanceof Error && error.message ? error.message : fallback;
}

export default function Submit() {
  const { submissionId = '' } = useParams();
  return <SubmitFlow key={submissionId} />;
}

function SubmitFlow() {
  const { submissionId = '' } = useParams();
  const nav = useNavigate();
  const { message } = AntdApp.useApp();
  const queryClient = useQueryClient();
  const [declarationForm] = Form.useForm();
  const [reflectionForm] = Form.useForm();
  const usedAi = Form.useWatch('usedAi', declarationForm);
  const [step, setStep] = useState(0);
  const [submittedSuccess, setSubmittedSuccess] = useState(false);

  const { data, error, refetch } = useQuery({
    queryKey: ['submission', submissionId],
    queryFn: () => studentApi.getSubmission(submissionId),
    enabled: !!submissionId,
  });

  useEffect(() => {
    if (!data || submittedSuccess) return;
    if (data.declaration && !declarationForm.isFieldsTouched()) {
      const declaration = data.declaration;
      declarationForm.setFieldsValue({ usedAi: declaration.usedAi == null ? undefined : declaration.usedAi ? 'Y' : 'N', scenes: declaration.scenes, ratio: declaration.estimateRatioPercent, notes: declaration.notes });
    }
    if (data?.reflection && !reflectionForm.isFieldsTouched()) {
      reflectionForm.setFieldsValue(Object.fromEntries(REFLECTION_QUESTIONS.map((question, index) => [`q${index}`, data.reflection?.answers.find((answer) => answer.q === question)?.a || ''])));
    }
  }, [data, declarationForm, reflectionForm, submittedSuccess]);

  const saveDecl = useMutation({
    mutationFn: (payload: Parameters<typeof studentApi.putDeclaration>[1]) =>
      studentApi.putDeclaration(submissionId, payload),
    onError: (error) => {
      message.error(getErrorMessage(error, '保存 AI 使用声明失败'));
    },
  });

  const saveRefl = useMutation({
    mutationFn: (payload: Parameters<typeof studentApi.putReflection>[1]) =>
      studentApi.putReflection(submissionId, payload),
    onError: (error) => {
      message.error(getErrorMessage(error, '保存写作反思失败'));
    },
  });

  const submit = useMutation({
    mutationFn: () => studentApi.submit(submissionId),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['student-tasks'] }),
        queryClient.invalidateQueries({ queryKey: ['student-dashboard'] }),
        queryClient.invalidateQueries({ queryKey: ['student-courses'] }),
        queryClient.invalidateQueries({ queryKey: ['submission', submissionId] }),
      ]);
      setSubmittedSuccess(true);
    },
    onError: (error) => {
      message.error(getErrorMessage(error, '提交失败，请稍后重试'));
    },
  });

  useEffect(() => {
    if (!submittedSuccess) return;
    const timer = window.setTimeout(() => nav('/s'), 3000);
    return () => window.clearTimeout(timer);
  }, [submittedSuccess, nav]);

  if (error) return <Alert type="error" showIcon message="稿件加载失败" description={error.message} action={<Button onClick={() => void refetch()}>重试</Button>} />;

  if (!data) {
    return <SubmitPageSkeleton />;
  }

  const { task, submission } = data;
  const submitAvailability = getSubmitAvailability({
    contentText: data.content.contentText,
    fallbackWordCount: data.content.wordCount ?? submission.wordCount,
    wordMin: task.wordMin,
    wordMax: task.wordMax,
    submissionState: submission.state,
  });
  const currentWordCount = submitAvailability.wordCount;
  const submitDisabled = submitAvailability.submitDisabled || isWritingClosed(task.deadline, submission.state);
  const submitDisabledReason = isWritingClosed(task.deadline, submission.state) ? '任务已截止，不能继续提交。' : submitAvailability.disabledReason;

  if (submittedSuccess) {
    return (
      <div style={{ maxWidth: 860, margin: '0 auto' }}>
        <Result
          status="success"
          title="提交成功"
          subTitle="系统已接收你的稿件，正在进入异步分析流程，约 3 秒后返回学生首页。"
          extra={[
            <Button key="home" type="primary" onClick={() => nav('/s')}>
              立即返回首页
            </Button>,
          ]}
        />
      </div>
    );
  }

  return (
    <div style={{ maxWidth: 860, margin: '0 auto' }}>
      <Title level={3} style={{ marginBottom: 4 }}>
        提交终稿
      </Title>
      <Text type="secondary">{task.title}</Text>

      <Steps
        current={step}
        items={[
          { title: '终稿预览' },
          { title: `AI 使用声明${task.allowNoDeclaration ? '（可选）' : ''}` },
          { title: '写作反思' },
          { title: '确认提交' },
        ]}
        style={{ margin: '24px 0' }}
      />

      {step === 0 ? (
        <div className="jx-card">
          <Paragraph type="secondary">
            当前字数：<b>{currentWordCount}</b> / 目标 {task.wordMin} - {task.wordMax}
          </Paragraph>
          {submitDisabledReason ? (
            <Alert
              type="error"
              showIcon
              message={submitDisabledReason}
              style={{ marginBottom: 12 }}
            />
          ) : null}
          <article aria-label="终稿正文" style={{ whiteSpace: 'pre-wrap', maxHeight: 360, overflow: 'auto', margin: '16px 0', padding: 16, border: '1px solid var(--border)', lineHeight: 1.9 }}>{data.content.contentText || '正文为空'}</article>
          <Alert
            type="info"
            showIcon
            message="提交后将冻结当前正文，并进入异步分析流程；教师要求修改前不可继续编辑。"
          />
          <div style={{ textAlign: 'right', marginTop: 16 }}>
            <Button type="primary" disabled={submitDisabled} onClick={() => setStep(1)}>
              下一步：填写 AI 声明
            </Button>
          </div>
        </div>
      ) : null}

        <Form
          style={{ display: step === 1 ? undefined : 'none' }}
          className="jx-card"
          layout="vertical"
          form={declarationForm}
          disabled={submitDisabled || saveDecl.isPending}
          onFinish={(values) => {
            const didUseAi = values.usedAi === 'Y';
            saveDecl.mutate({
              usedAi: values.usedAi == null ? null : didUseAi,
              scenes: didUseAi ? (values.scenes || []) : [],
              estimateRatioPercent: didUseAi ? (values.ratio || 0) : 0,
              notes: values.notes?.trim() || '',
            }, { onSuccess: () => setStep(2) });
          }}
        >
          <Form.Item
            name="usedAi"
            label="是否使用过 AI"
            rules={[{ required: !task.allowNoDeclaration, message: '请选择是否使用过 AI' }]}
          >
            <Radio.Group>
              <Radio value="Y">是</Radio>
              <Radio value="N">否</Radio>
            </Radio.Group>
          </Form.Item>

          <Form.Item name="scenes" label="使用过的 AI 场景">
            <Checkbox.Group disabled={usedAi !== 'Y'}>
              {task.allowedAiScenes.map((scene) => (
                <Checkbox key={scene} value={scene}>
                  {AI_SCENE_LABEL[scene as AiScene]}
                </Checkbox>
              ))}
            </Checkbox.Group>
          </Form.Item>

          <Form.Item name="ratio" label="预估 AI 生成内容占终稿比例" initialValue={0}>
            <Slider disabled={usedAi !== 'Y'} min={0} max={100} marks={{ 0: '0%', 30: '30%', 60: '60%', 100: '100%' }} />
          </Form.Item>

          <Form.Item name="notes" label="补充说明">
            <Input.TextArea rows={3} placeholder="可以说明在哪些段落、以何种方式使用了 AI" />
          </Form.Item>

          <Space>
            <Button onClick={() => setStep(0)}>上一步</Button>
            <Button type="primary" htmlType="submit" loading={saveDecl.isPending}>
              下一步：写作反思
            </Button>
          </Space>
        </Form>

        <Form
          style={{ display: step === 2 ? undefined : 'none' }}
          className="jx-card"
          layout="vertical"
          form={reflectionForm}
          disabled={submitDisabled || saveRefl.isPending}
          onFinish={(values) => {
            saveRefl.mutate({
              answers: REFLECTION_QUESTIONS.map((question, index) => ({
                q: question,
                a: values[`q${index}`]?.trim() || '',
              })),
            }, { onSuccess: () => setStep(3) });
          }}
        >
          <Alert
            type="warning"
            showIcon
            message="写作反思为必填项，系统需要这些过程信息来辅助后续合规分析。"
            style={{ marginBottom: 16 }}
          />
          {REFLECTION_QUESTIONS.map((question, index) => (
            <Form.Item
              key={question}
              name={`q${index}`}
              label={question}
              rules={[{ required: true, whitespace: true, message: '请填写这一题' }]}
            >
              <Input.TextArea rows={3} />
            </Form.Item>
          ))}

          <Space>
            <Button onClick={() => setStep(1)}>上一步</Button>
            <Button type="primary" htmlType="submit" loading={saveRefl.isPending}>
              下一步：确认提交
            </Button>
          </Space>
        </Form>

      {step === 3 ? (
        <div className="jx-card" style={{ textAlign: 'center' }}>
          <Title level={4}>准备好提交了吗？</Title>
          <Paragraph type="secondary">
            提交后系统会开始异步分析。如果检测到风格突变片段，后续可能会生成 1-2 个补充说明问题，但不会阻塞教师复核。
          </Paragraph>
          {submitDisabledReason ? (
            <Alert
              type="error"
              showIcon
              message={submitDisabledReason || `当前字数需在 ${task.wordMin} - ${task.wordMax} 字之间。`}
              style={{ marginBottom: 16, textAlign: 'left' }}
            />
          ) : null}
          <Space>
            <Button onClick={() => setStep(2)}>上一步</Button>
            <Tooltip title={submitDisabled ? submitDisabledReason : ''}>
              <Button
                type="primary"
                size="large"
                onClick={() => submit.mutate()}
                loading={submit.isPending}
                disabled={submitDisabled}
              >
                确认提交
              </Button>
            </Tooltip>
          </Space>
        </div>
      ) : null}
    </div>
  );
}
