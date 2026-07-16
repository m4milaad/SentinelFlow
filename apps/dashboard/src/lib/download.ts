export const downloadText = (name: string, text: string, type: string) => {
  const url = URL.createObjectURL(new Blob([text], { type }));
  const link = document.createElement("a");
  link.href = url;
  link.download = name;
  link.click();
  URL.revokeObjectURL(url);
};

export const downloadJson = (name: string, data: unknown) =>
  downloadText(name, JSON.stringify(data, null, 2), "application/json");
