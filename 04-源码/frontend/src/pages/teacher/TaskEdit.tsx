import { DataLoadError } from '@/components/DataLoadError';
import { useEffect } from 'react';
import { Alert, App as AntdApp, Button, Card, Checkbox, DatePicker, Form, Input, InputNumber, Select, Space, Switch, Typography } from 'antd';
import { useMutation, useQuery } from '@tanstack/react-query';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';
import dayjs from 'dayjs';
import { teacherApi } from '@/api/teacher.api';
import { FormPageSkeleton } from '@/components/skeletons/PageSkeletons';
import { AI_SCENE_LABEL } from '@/constants/copy';
import { AiScene } from '@/types/enums';
import { buildPasteRuleDescription, DEFAULT_CLIPBOARD_RULES, resolveClipboardRules } from '@/utils/clipboardRules';

const { Paragraph, Title, Text } = Typography;

export default function TaskEdit() {
  const { id } = useParams();
  const [searchParams] = useSearchParams();
  const presetCourseId = searchParams.get('courseId');
  const isNew = !id || id === 'new';
  const [form] = Form.useForm();
  const nav = useNavigate();
  const { message } = AntdApp.useApp();
  const clipboardRuleDraft = Form.useWatch('clipboardRuleJson', form) as Record<string, unknown> | undefined;
  const previewClipboardRules = resolveClipboardRules({ clipboardRuleJson: clipboardRuleDraft });

  const coursesQuery = useQuery({
    queryKey: ['teacher-courses'],
    queryFn: () => teacherApi.listCourses(),
  });
  const taskQuery = useQuery({
    queryKey: ['teacher-task', id],
    queryFn: () => teacherApi.getTask(id!),
    enabled: !isNew && !!id,
  });
  const courses = coursesQuery.data ?? [];
  const data = taskQuery.data;
  const rulesLocked = !!data?.rulesLocked;

  useEffect(() => {
    if (data) {
      form.setFieldsValue({
        ...data,
        deadline: data.deadline ? dayjs(data.deadline) : null,
        clipboardRuleJson: resolveClipboardRules(data),
      });
      return;
    }
    form.setFieldsValue({
      wordMin: 2000,
      wordMax: 3000,
      allowedAiScenes: [AiScene.OUTLINE, AiScene.POLISH],
      allowNoDeclaration: false,
      courseId: presetCourseId || undefined,
      clipboardRuleJson: DEFAULT_CLIPBOARD_RULES,
    });
  }, [data, form, presetCourseId]);

  const save = useMutation({
    mutationFn: (values: Record<string, unknown>) =>
      isNew ? teacherApi.createTask(values) : teacherApi.updateTask(id!, values),
    onSuccess: (task) => {
      message.success(isNew ? '任务已创建' : '任务已更新');
      nav(task.courseId ? `/t/courses/${task.courseId}` : '/t/tasks');
    },
    onError: (error) => {
      message.error(error instanceof Error ? error.message : '保存任务失败');
    },
  });

  const pageLoadError = coursesQuery.error || taskQuery.error;
  if (pageLoadError) return <DataLoadError error={pageLoadError} onRetry={() => { void coursesQuery.refetch(); void taskQuery.refetch(); }} />;

  if (coursesQuery.isLoading || (!isNew && taskQuery.isLoading)) {
    return <FormPageSkeleton />;
  }

  return (
    <div style={{ maxWidth: 960 }}>
      <Title level={3}>{isNew ? '发布任务' : '编辑任务'}</Title>
      {rulesLocked && <Alert type="info" showIcon message="已有学生提交，判定规则已锁定" description="为保持历次分析依据一致，课程、截止时间、字数、AI 和粘贴规则不能再修改；仍可修改标题与任务说明。" style={{ marginBottom: 16 }} />}
      <Form
        form={form}
        layout="vertical"
        onFinish={(values) =>
          save.mutate({
            ...values,
            deadline: values.deadline ? (values.deadline as dayjs.Dayjs).toISOString() : null,
            clipboardRuleJson: resolveClipboardRules({
              clipboardRuleJson: (values.clipboardRuleJson as Record<string, unknown> | undefined) ?? DEFAULT_CLIPBOARD_RULES,
            }),
          })
        }
      >
        <Card size="small" title="基本信息" style={{ marginBottom: 16 }}>
          <Form.Item name="title" label="任务标题" rules={[{ required: true, message: '请输入任务标题' }]}>
            <Input placeholder="作文、报告或作业标题" />
          </Form.Item>
          <Space style={{ width: '100%' }} align="start">
            <Form.Item name="courseId" label="课程" rules={[{ required: true, message: '请选择课程' }]} style={{ flex: 1 }}>
              <Select
                showSearch
                options={courses.map((course) => ({ value: course.id, label: `${course.name}${course.term ? ` · ${course.term}` : ''}` }))}
                placeholder="请选择你已分配的课程"
                optionFilterProp="label"
                disabled={rulesLocked || (isNew && !!presetCourseId)}
              />
            </Form.Item>
            <Form.Item name="deadline" label="截止时间" rules={[{ required: true, message: '请选择截止时间' }]}>
              <DatePicker disabled={rulesLocked} showTime style={{ width: 220 }} />
            </Form.Item>
          </Space>
          <Space>
            <Form.Item name="wordMin" label="最少字数" rules={[{ required: true, message: '请输入最少字数' }]}>
              <InputNumber disabled={rulesLocked} min={0} />
            </Form.Item>
            <Form.Item name="wordMax" label="最多字数" dependencies={['wordMin']} rules={[{ required: true, message: '请输入最多字数' }, ({ getFieldValue }) => ({ validator: (_, value) => Number.isInteger(value) && value >= Number(getFieldValue('wordMin') || 0) ? Promise.resolve() : Promise.reject(new Error('最多字数需为不小于最少字数的整数')) })]}>
              <InputNumber disabled={rulesLocked} min={0} />
            </Form.Item>
          </Space>
          <Form.Item name="description" label="任务说明">
            <Input.TextArea rows={5} placeholder="在这里填写作业要求" />
          </Form.Item>
        </Card>

        <Card size="small" title="AI 与声明规则" style={{ marginBottom: 16 }}>
          <Form.Item name="allowedAiScenes" label="允许的 AI 场景">
            <Checkbox.Group disabled={rulesLocked}>
              {Object.values(AiScene).map((scene) => (
                <Checkbox key={scene} value={scene}>{AI_SCENE_LABEL[scene]}</Checkbox>
              ))}
            </Checkbox.Group>
          </Form.Item>
          <Form.Item name="allowNoDeclaration" label="允许无声明提交" valuePropName="checked">
            <Switch disabled={rulesLocked} />
          </Form.Item>
        </Card>

        <Card size="small" title="粘贴合规规则" style={{ marginBottom: 16 }}>
          <Space size={16} align="start" wrap>
            <Form.Item
              name={['clipboardRuleJson', 'smallMax']}
              label="直接放行上限"
              extra="外部粘贴不超过该字数时，学生端允许直接粘贴。"
              rules={[{ required: true, message: '请输入直接放行上限' }]}
            >
              <InputNumber disabled={rulesLocked} min={0} precision={0} style={{ width: 180 }} />
            </Form.Item>
            <Form.Item
              name={['clipboardRuleJson', 'quoteMax']}
              label="引用降级上限"
              extra="超过直接放行上限且不超过该值时，学生端会转成引用块。"
              rules={[
                { required: true, message: '请输入引用降级上限' },
                ({ getFieldValue }) => ({
                  validator(_, value) {
                    if (typeof value !== 'number') {
                      return Promise.reject(new Error('请输入引用降级上限'));
                    }
                    const smallMax = Number(getFieldValue(['clipboardRuleJson', 'smallMax']) ?? 0);
                    if (value < smallMax) {
                      return Promise.reject(new Error('需大于等于直接放行上限'));
                    }
                    return Promise.resolve();
                  },
                }),
              ]}
            >
              <InputNumber disabled={rulesLocked} min={0} precision={0} style={{ width: 180 }} />
            </Form.Item>
          </Space>
          <Paragraph style={{ marginBottom: 6 }}>
            <Text strong>学生端提示预览：</Text> {buildPasteRuleDescription(previewClipboardRules)}
          </Paragraph>
          <Text type="secondary">超过引用降级上限后，学生端会直接拦截该次外部粘贴。</Text>
        </Card>

        <Space>
          <Button onClick={() => nav(-1)}>取消</Button>
          <Button type="primary" htmlType="submit" loading={save.isPending}>
            {isNew ? '发布任务' : '保存修改'}
          </Button>
        </Space>
      </Form>
    </div>
  );
}
