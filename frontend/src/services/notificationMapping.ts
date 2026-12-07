export type BackendNotification = {
  id: string; recipientUserId: string; title: string; message: string; type: string;
  relatedRequestId: string | null; read: boolean; createdAt: string;
};

export function mapNotification(item: BackendNotification) {
  return {
    id: item.id, title: item.title, text: item.message,
    time: new Date(item.createdAt).toLocaleString(), unread: !item.read,
    type: item.type, relatedRequestId: item.relatedRequestId, createdAt: item.createdAt,
  };
}
